"""Restore the project's three CPLID image splits from an offline source."""
import argparse
import hashlib
import json
import re
from contextlib import contextmanager
from pathlib import Path, PurePosixPath
from zipfile import BadZipFile, ZipFile


def relative_key(value):
    """Accept only portable manifest paths relative to the dataset or archive."""
    if not isinstance(value, str) or any(
        not part or part in {".", ".."} or "\\" in part or ":" in part for part in value.split("/")
    ):
        raise ValueError(f"Invalid relative path in manifest: {value!r}")
    return value


def load_images(dataset):
    manifest = json.loads((dataset / "manifest.json").read_text(encoding="utf-8"))
    images = {}
    for row in manifest["images"]:
        split = row["split"]
        if split not in {"train", "val", "test"}:
            continue
        image = relative_key(row["image_file"])
        source = relative_key(row["source_file"])
        digest = row["sha256"]
        if (PurePosixPath(image).parent.parts != ("images", split) or image in images
                or not re.fullmatch(r"[0-9a-f]{64}", digest)):
            raise ValueError(f"Invalid or duplicate image entry: {image}")
        if not (dataset / image).resolve().is_relative_to(dataset):
            raise ValueError(f"Destination escapes the dataset: {image}")
        images[image] = (source, digest)
    if not images or len(images) != manifest["counts"]["included_images"]:
        raise ValueError("Manifest image count disagrees with included_images")
    return images


@contextmanager
def source_reader(path, images):
    """Match raw CPLID paths or the names from an already prepared dataset."""
    if path.is_dir():
        def is_root(folder):
            return (folder / "Normal_Insulators" / "images").is_dir() or (folder / "images").is_dir()
        root = path
        if not is_root(root):
            roots = [p for p in path.iterdir() if p.is_dir() and is_root(p)]
            if len(roots) != 1:
                raise ValueError("Expected a CPLID directory or a prepared dataset directory")
            root = roots[0]
        def read(image, source):
            original = root / source
            return (original if original.is_file() else root / image).read_bytes()
        yield read
    else:
        with ZipFile(path) as archive:
            wanted = set(images) | {source for source, _ in images.values()}
            members = {}
            for info in archive.infolist():
                parts = PurePosixPath(info.filename).parts
                # Official CPLID paths and prepared image paths each have three components.
                key = "/".join(parts[-3:])
                if not info.is_dir() and key in wanted:
                    if key in members:
                        raise ValueError(f"Ambiguous image in archive: {key}")
                    members[key] = info
            def read(image, source):
                entry = members.get(source) or members.get(image)
                if entry is None:
                    raise ValueError(f"Missing source image: {source}")
                return archive.read(entry)
            yield read


def restore(source, dataset):
    dataset = dataset.resolve()
    images = load_images(dataset)
    pending = {}
    for image, (original, digest) in images.items():
        target = dataset / image
        if target.exists() or target.is_symlink():
            if not target.is_file() or hashlib.sha256(target.read_bytes()).hexdigest() != digest:
                raise ValueError(f"Existing file differs from manifest: {target}")
        else:
            pending[image] = (original, digest)
    if pending:
        with source_reader(source, pending) as read:
            for image, (original, digest) in pending.items():
                data = read(image, original)
                if hashlib.sha256(data).hexdigest() != digest:
                    raise ValueError(f"Source file differs from manifest: {original}")
                target = dataset / image
                target.parent.mkdir(parents=True, exist_ok=True)
                # Exclusive creation also protects files created after the preflight check.
                output = target.open("xb")
                try:
                    with output:
                        output.write(data)
                except BaseException:
                    target.unlink(missing_ok=True)
                    raise
    print(f"Restored {len(pending)} images; {len(images) - len(pending)} already verified.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="Local CPLID ZIP, CPLID directory or prepared dataset")
    parser.add_argument("--dataset", type=Path, default=Path(__file__).resolve().parents[1] / "python" / "dataset",
                        help="Target directory containing the project's manifest.json")
    args = parser.parse_args()
    try:
        restore(args.source, args.dataset)
    except (OSError, ValueError, KeyError, TypeError, BadZipFile) as error:
        parser.exit(1, f"Image restoration failed: {error}\n")


if __name__ == "__main__":
    main()
