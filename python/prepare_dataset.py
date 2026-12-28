#!/usr/bin/env python3
"""Build a grouped, auditable, single-class CPLID YOLO dataset."""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import random
import shutil
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from collections import defaultdict
from pathlib import Path, PurePosixPath

from PIL import Image, UnidentifiedImageError

DATASET_URL = "https://github.com/InsulatorData/InsulatorDataSet/archive/refs/heads/master.zip"
DEFAULT_SEED = 20261226
IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png"}
NORMAL = "Normal_Insulators"
SYNTHETIC = "Defective_Insulators"
SPLITS = ("train", "val", "test")


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def convert_voc(xml_text: str, width: int, height: int) -> tuple[list[str], int]:
    """Convert VOC's 1-based inclusive bounds into YOLO pixel-edge bounds."""
    labels: list[str] = []
    malformed = 0
    root = ET.fromstring(xml_text)
    for obj in root.findall("object"):
        name = (obj.findtext("name") or "").strip().lower()
        if name and name not in {"insulator", "insulator_string", "string"}:
            continue
        box = obj.find("bndbox")
        try:
            if box is None:
                raise ValueError("missing bndbox")
            xmin = int(float(box.findtext("xmin", ""))) - 1
            ymin = int(float(box.findtext("ymin", ""))) - 1
            xmax = int(float(box.findtext("xmax", "")))
            ymax = int(float(box.findtext("ymax", "")))
            xmin, ymin = max(0, xmin), max(0, ymin)
            xmax, ymax = min(width, xmax), min(height, ymax)
            if xmin >= xmax or ymin >= ymax:
                raise ValueError("empty or out-of-bounds box")
            cx, cy = (xmin + xmax) / (2 * width), (ymin + ymax) / (2 * height)
            bw, bh = (xmax - xmin) / width, (ymax - ymin) / height
            labels.append(f"0 {cx:.6f} {cy:.6f} {bw:.6f} {bh:.6f}")
        except (TypeError, ValueError, OverflowError):
            malformed += 1
    return labels, malformed


def _valid_source_root(path: Path) -> bool:
    return all((path / folder).is_dir() for folder in (NORMAL, SYNTHETIC))


def find_source_root(path: Path) -> Path:
    path = path.expanduser().resolve()
    if path.is_file() and zipfile.is_zipfile(path):
        extraction = path.parent / "cplid"
        with zipfile.ZipFile(path) as archive:
            for info in archive.infolist():
                member = PurePosixPath(info.filename)
                if member.is_absolute() or ".." in member.parts:
                    raise ValueError(f"unsafe source archive path: {info.filename}")
            archive.extractall(extraction)
        path = extraction
    if _valid_source_root(path):
        return path
    candidates = [candidate.parent for candidate in path.rglob("Normal_Insulators/images")
                  if _valid_source_root(candidate.parent)]
    if not candidates:
        raise FileNotFoundError(f"CPLID folders Normal_Insulators and Defective_Insulators not found in {path}")
    return min(candidates, key=lambda candidate: (len(candidate.parts), str(candidate)))


def _p_hash(path: Path) -> tuple[int, tuple[int, int, int]] | None:
    try:
        with Image.open(path) as image:
            image = image.convert("RGB")
            rgb = image.resize((16, 16), Image.Resampling.BILINEAR)
            means = tuple(sum(rgb.getchannel(channel).get_flattened_data()) // 256 for channel in range(3))
            gray = image.convert("L").resize((32, 32), Image.Resampling.BILINEAR)
            pixels = gray.load()
            cosine = [[math.cos((2 * x + 1) * u * math.pi / 64) for x in range(32)]
                      for u in range(8)]
            intermediate = [[sum(pixels[x, y] * cosine[u][x] for x in range(32))
                             for u in range(8)] for y in range(32)]
            values = [sum(intermediate[y][u] * cosine[v][y] for y in range(32))
                      for v in range(8) for u in range(8)]
            median = sorted(values[1:])[len(values[1:]) // 2]
            fingerprint = sum(1 << index for index, value in enumerate(values) if index and value > median)
            return fingerprint, means
    except (OSError, UnidentifiedImageError):
        return None


class _UnionFind:
    def __init__(self, values: list[str]):
        self.parent = {value: value for value in values}
        self.size = {value: 1 for value in values}

    def find(self, value: str) -> str:
        while self.parent[value] != value:
            self.parent[value] = self.parent[self.parent[value]]
            value = self.parent[value]
        return value

    def union(self, left: str, right: str) -> None:
        a, b = self.find(left), self.find(right)
        if a == b:
            return
        if self.size[a] < self.size[b]:
            a, b = b, a
        self.parent[b] = a
        self.size[a] += self.size[b]


def _group_records(records: list[dict]) -> dict[str, list[str]]:
    eligible = [row for row in records if row["_eligible"]]
    uf = _UnionFind([row["source_file"] for row in eligible])
    evidence: dict[str, set[str]] = defaultdict(set)

    # CPLID's real UAV images retain numeric acquisition identifiers in their
    # filenames. Link nearby identifiers conservatively as consecutive frames.
    by_prefix: dict[str, list[tuple[int, str]]] = defaultdict(list)
    for row in eligible:
        if row["source"] != NORMAL:
            continue
        stem = Path(row["source_file"]).stem
        if stem.isdigit():
            by_prefix["normal"].append((int(stem), row["source_file"]))
    for numbered in by_prefix.values():
        numbered.sort()
        for (previous_id, previous), (current_id, current) in zip(numbered, numbered[1:]):
            if current_id - previous_id <= 5:
                uf.union(previous, current)
                evidence[previous].add("nearby_original_numeric_capture_ids")
                evidence[current].add("nearby_original_numeric_capture_ids")

    # Pixel-identical and very close visual duplicates stay together, including
    # cross-folder copies. A small radius intentionally favors fewer false joins.
    fingerprints: dict[str, tuple[int, tuple[int, int, int]]] = {}
    by_hash: dict[int, list[str]] = defaultdict(list)
    for row in eligible:
        fingerprint = _p_hash(Path(row["_image_path"]))
        if fingerprint is not None:
            fingerprints[row["source_file"]] = fingerprint
            by_hash[fingerprint[0]].append(row["source_file"])
    ordered = list(fingerprints)
    for index, left in enumerate(ordered):
        hash_left, mean_left = fingerprints[left]
        for right in ordered[index + 1:]:
            hash_right, mean_right = fingerprints[right]
            if (hash_left ^ hash_right).bit_count() <= 4 and \
                    sum(abs(x - y) for x, y in zip(mean_left, mean_right)) <= 48:
                uf.union(left, right)
                evidence[left].add("perceptual_hash_duplicate_match")
                evidence[right].add("perceptual_hash_duplicate_match")

    components: dict[str, list[str]] = defaultdict(list)
    for row in eligible:
        components[uf.find(row["source_file"])].append(row["source_file"])
    groups: dict[str, list[str]] = {}
    row_by_source = {row["source_file"]: row for row in eligible}
    for members in components.values():
        members.sort()
        digest = hashlib.sha256("\n".join(members).encode("utf-8")).hexdigest()[:16]
        group_id = f"cplid-{digest}"
        group_evidence = sorted({item for member in members for item in evidence[member]})
        if any(row_by_source[member].get("_tower_id") for member in members):
            basis = "tower"
            detail = "shared tower identifier parsed from VOC metadata"
        elif "nearby_original_numeric_capture_ids" in group_evidence:
            basis = "burst"
            detail = "original numeric UAV capture identifiers differ by at most five"
        elif "perceptual_hash_duplicate_match" in group_evidence:
            basis = "scene"
            detail = "very close 64-bit perceptual hash and similar channel means"
        else:
            basis = "scene"
            detail = "singleton: no tower, adjacent-capture, or near-duplicate evidence in supplied metadata"
        for member in members:
            row = row_by_source[member]
            row["group_id"] = group_id
            row["group_basis"] = basis
            row["group_evidence"] = detail
        groups[group_id] = members
    return groups


def split_groups(groups: dict[str, list[str]], seed: int = DEFAULT_SEED) -> dict[str, str]:
    """Deterministically approximate 70/20/10 by image count without splitting groups."""
    if not groups:
        return {}
    rng = random.Random(seed)
    names = list(groups)
    rng.shuffle(names)
    tie_order = {name: index for index, name in enumerate(names)}
    names.sort(key=lambda name: (-len(groups[name]), tie_order[name]))
    targets = {"train": 0.70, "val": 0.20, "test": 0.10}
    total = sum(len(members) for members in groups.values())
    target_sizes = {name: total * fraction for name, fraction in targets.items()}
    sizes = {name: 0 for name in SPLITS}
    result: dict[str, str] = {}
    for group_id in names:
        count = len(groups[group_id])
        def cost(split: str) -> float:
            return sum(((sizes[name] + (count if name == split else 0) - target_sizes[name]) ** 2)
                       / max(target_sizes[name], 1.0) for name in SPLITS)
        selected = min(SPLITS, key=lambda name: (cost(name), SPLITS.index(name)))
        result[group_id] = selected
        sizes[selected] += count
    if len(groups) >= 3:
        missing = [name for name in SPLITS if name not in result.values()]
        for split in missing:
            donors = [group for group, assigned in result.items()
                      if assigned == "train" and sum(v == "train" for v in result.values()) > 1]
            if not donors:
                donors = [group for group, assigned in result.items()
                          if sum(v == assigned for v in result.values()) > 1]
            chosen = min(donors, key=lambda group: (len(groups[group]), tie_order[group]))
            result[chosen] = split
    return result


def _find_annotation(source_root: Path, source: str, stem: str) -> Path | None:
    if source == NORMAL:
        folder = source_root / source / "labels"
    else:
        folder = source_root / source / "labels" / "insulator"
    matches = list(folder.glob(stem + ".xml"))
    return matches[0] if matches else None


def _read_tower(xml_path: Path | None) -> str | None:
    if xml_path is None:
        return None
    try:
        root = ET.parse(xml_path).getroot()
        for element in root.iter():
            if element.tag.strip().lower().replace("_", "") in {"towerid", "towercode", "towernumber"}:
                value = (element.text or "").strip()
                if value:
                    return value
    except ET.ParseError:
        return None
    return None


def prepare_dataset(source_dir: Path | str, output_dir: Path | str, seed: int = DEFAULT_SEED) -> dict:
    source_root = find_source_root(Path(source_dir))
    output = Path(output_dir).expanduser().resolve()
    if output.exists():
        shutil.rmtree(output)
    for split in SPLITS:
        (output / "images" / split).mkdir(parents=True, exist_ok=True)
        (output / "labels" / split).mkdir(parents=True, exist_ok=True)

    records: list[dict] = []
    malformed_total = 0
    for source in (NORMAL, SYNTHETIC):
        image_dir = source_root / source / "images"
        for image_path in sorted(image_dir.iterdir()):
            if not image_path.is_file() or image_path.suffix.lower() not in IMAGE_EXTENSIONS:
                continue
            source_file = image_path.relative_to(source_root).as_posix()
            annotation = _find_annotation(source_root, source, image_path.stem)
            row = {
                "source": source,
                "source_file": source_file,
                "source_image": None,
                "label_source": (annotation.relative_to(source_root).as_posix() if annotation else None),
                "sha256": sha256_file(image_path),
                "group_id": None,
                "group_basis": "synthetic_source" if source == SYNTHETIC else "scene",
                "group_evidence": "source image not declared by CPLID annotation",
                "split": "demo_only" if source == SYNTHETIC else "excluded",
                "box_count": 0,
                "bad_box_count": 0,
                "exclusion_reason": None,
                "_image_path": str(image_path),
                "_eligible": False,
                "_tower_id": _read_tower(annotation),
            }
            try:
                with Image.open(image_path) as image:
                    width, height = image.size
                    image.verify()
                if width <= 0 or height <= 0:
                    raise ValueError("invalid image dimensions")
            except (OSError, ValueError, UnidentifiedImageError) as exc:
                row["exclusion_reason"] = f"image_decode_error: {type(exc).__name__}"
                records.append(row)
                continue
            if annotation is None:
                row["exclusion_reason"] = "missing_insulator_annotation"
                records.append(row)
                continue
            try:
                labels, bad_count = convert_voc(annotation.read_text(encoding="utf-8"), width, height)
            except (ET.ParseError, OSError, UnicodeError):
                row["exclusion_reason"] = "invalid_voc_annotation"
                records.append(row)
                continue
            row["box_count"] = len(labels)
            row["bad_box_count"] = bad_count
            malformed_total += bad_count
            if source == SYNTHETIC:
                # The upstream XML identifies its original database as Unknown.
                # Such images are retained in the provenance ledger, not scored.
                row["exclusion_reason"] = "synthetic_source_unknown_cannot_prevent_split_leakage"
                records.append(row)
                continue
            if not labels:
                row["exclusion_reason"] = "no_valid_insulator_boxes"
                records.append(row)
                continue
            row["_eligible"] = True
            row["exclusion_reason"] = None
            row["_labels"] = labels
            records.append(row)

    groups = _group_records(records)
    group_splits = split_groups(groups, seed)
    for row in records:
        if row["_eligible"]:
            row["split"] = group_splits[row["group_id"]]
            safe_name = f"{row['source']}__{Path(row['source_file']).name}"
            image_target = output / "images" / row["split"] / safe_name
            label_target = output / "labels" / row["split"] / (Path(safe_name).stem + ".txt")
            shutil.copyfile(row["_image_path"], image_target)
            label_target.write_text("\n".join(row["_labels"]) + "\n", encoding="utf-8")
            row["image_file"] = f"images/{row['split']}/{safe_name}"
            row["label_file"] = f"labels/{row['split']}/{Path(safe_name).stem}.txt"
        else:
            row["image_file"] = None
            row["label_file"] = None
            if row["group_id"] is None:
                identity = hashlib.sha256(row["source_file"].encode("utf-8")).hexdigest()[:16]
                row["group_id"] = f"cplid-{identity}"
        row.pop("_image_path", None)
        row.pop("_labels", None)
        row.pop("_eligible", None)
        row.pop("_tower_id", None)

    records.sort(key=lambda row: row["source_file"])
    counts = {}
    for split in SPLITS:
        split_rows = [row for row in records if row["split"] == split]
        counts[split] = {"images": len(split_rows), "boxes": sum(row["box_count"] for row in split_rows),
                         "groups": len({row["group_id"] for row in split_rows})}
    (output / "data.yaml").write_text(
        "path: .\ntrain: images/train\nval: images/val\ntest: images/test\nnc: 1\nnames:\n  0: insulator_string\n",
        encoding="utf-8",
    )
    manifest = {
        "dataset": "CPLID",
        "upstream": "https://github.com/InsulatorData/InsulatorDataSet",
        "seed": seed,
        "class_code_mapping": {"insulator_string": "STRING"},
        "grouping": {
            "policy": "tower ID where declared, adjacent original numeric UAV capture IDs, and conservative near-duplicate grouping",
            "capture_id_gap_max": 5,
            "perceptual_hash_hamming_max": 4,
            "split_target": {"train": 0.70, "val": 0.20, "test": 0.10},
            "limitations": "CPLID VOC files do not provide tower identifiers or reliable provenance for synthetic images. Similarity grouping can identify adjacent IDs and close visual duplicates, but cannot prove that visually distinct pictures never share a scene.",
        },
        "counts": {"all_manifest_images": len(records), "included_images": sum(v["images"] for v in counts.values()),
                   "excluded_synthetic_demo_only": sum(row["split"] == "demo_only" for row in records),
                   "excluded_other": sum(row["split"] == "excluded" for row in records),
                   "malformed_boxes_omitted": malformed_total, "splits": counts},
        "images": records,
    }
    (output / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    used = {name: set() for name in SPLITS}
    for row in records:
        if row["split"] in used:
            used[row["split"]].add(row["group_id"])
    if any(used[a] & used[b] for a, b in (("train", "val"), ("train", "test"), ("val", "test"))):
        raise AssertionError("a source group was assigned to more than one split")
    for split in SPLITS:
        image_files = list((output / "images" / split).iterdir())
        label_files = list((output / "labels" / split).iterdir())
        if len(image_files) != len(label_files):
            raise AssertionError(f"image/label count mismatch in {split}")
        print(f"{split}: {len(image_files)} images, {counts[split]['boxes']} boxes, {counts[split]['groups']} groups")
    print(f"excluded synthetic images: {manifest['counts']['excluded_synthetic_demo_only']} (source image not established)")
    print(f"excluded other images: {manifest['counts']['excluded_other']}; malformed boxes omitted: {malformed_total}")
    return manifest["counts"]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-dir", type=Path, default=Path(__file__).resolve().parents[1] / "data" / "cplid")
    parser.add_argument("--output-dir", type=Path, default=Path(__file__).resolve().parent / "dataset")
    parser.add_argument("--seed", type=int, default=DEFAULT_SEED)
    parser.add_argument("--download", action="store_true", help="download the official CPLID ZIP if no source exists")
    args = parser.parse_args()
    if args.download and not args.source_dir.exists():
        args.source_dir.parent.mkdir(parents=True, exist_ok=True)
        archive = args.source_dir.parent / "cplid.zip"
        urllib.request.urlretrieve(DATASET_URL, archive)
        print(f"downloaded official source archive: {archive}")
    prepare_dataset(args.source_dir, args.output_dir, args.seed)


if __name__ == "__main__":
    main()
