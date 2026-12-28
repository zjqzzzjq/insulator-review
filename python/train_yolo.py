"""Train the single-class detector from the grouped CPLID split supplied by part B."""
import argparse
import hashlib
import json
from pathlib import Path

import yaml


def read_dataset(path: Path) -> dict:
    data = yaml.safe_load(path.read_text(encoding="utf-8"))
    names = data.get("names")
    if isinstance(names, dict):
        names = [names.get(0, names.get("0"))] if len(names) == 1 else []
    if names != ["insulator_string"] or data.get("nc", 1) != 1:
        raise ValueError("Expected one class named insulator_string")
    # Resolve relative to the supplied YAML, independently of machine-wide YOLO settings.
    root = (path.parent / data.get("path", ".")).resolve()
    for split in ("train", "val", "test"):
        entries = data[split] if isinstance(data[split], list) else [data[split]]
        if not entries or not all((root / entry).exists() for entry in entries):
            raise ValueError(f"Missing {split} inputs under {root}")
    return {**data, "path": str(root)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data", required=True, type=Path)
    parser.add_argument("--weights", default="yolo26n.pt")
    parser.add_argument("--output", type=Path, default=Path("runs/insulator"))
    parser.add_argument("--epochs", type=int, default=50)
    parser.add_argument("--batch", type=int, default=4)
    parser.add_argument("--workers", type=int, default=2)
    parser.add_argument("--device", default="0")
    parser.add_argument("--seed", type=int, default=20261226)
    args = parser.parse_args()
    if args.epochs < 1 or args.batch < 1:
        parser.error("epochs and batch must be positive")
    data_file = args.data.resolve()
    data = read_dataset(data_file)
    group_manifest = data_file.with_name("manifest.json")
    import ultralytics
    from ultralytics import YOLO

    model = YOLO(args.weights)
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=False)
    effective = output / "data.resolved.yaml"
    effective.write_text(yaml.safe_dump(data, allow_unicode=True), encoding="utf-8")
    settings = dict(imgsz=1280, epochs=args.epochs, batch=args.batch, workers=args.workers,
                    device=args.device, seed=args.seed, deterministic=True, amp=True, save=True,
                    save_period=2, project=str(output), name="train", exist_ok=True)
    (output / "training.json").write_text(json.dumps({
        "ultralytics": ultralytics.__version__, "data": str(data_file),
        "dataYamlSha256": hashlib.sha256(data_file.read_bytes()).hexdigest(),
        "groupManifestSha256": hashlib.sha256(group_manifest.read_bytes()).hexdigest() if group_manifest.is_file() else None,
        "weights": args.weights, **settings}, indent=2), encoding="utf-8")
    model.train(data=str(effective), **settings)


if __name__ == "__main__":
    main()

