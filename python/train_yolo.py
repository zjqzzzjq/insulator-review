"""Train the single-class detector from the grouped CPLID split supplied by part B."""
import argparse
import hashlib
import json
import math
import os
import time
from pathlib import Path

import yaml


def validation_metrics(values):
    return {
        key: float(values[key])
        for key in ("metrics/precision(B)", "metrics/recall(B)", "metrics/mAP50(B)")
        if values.get(key) is not None and 0 <= float(values[key]) <= 1
    }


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


def train(args, report):
    data_file = args.data.resolve()
    data = read_dataset(data_file)
    group_manifest = data_file.with_name("manifest.json")
    import torch
    import ultralytics
    from ultralytics import YOLO

    device = ("0" if torch.cuda.is_available() else "cpu") if args.device == "auto" else args.device
    model = YOLO(args.weights)
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=False)
    effective = output / "data.resolved.yaml"
    effective.write_text(yaml.safe_dump(data, allow_unicode=True), encoding="utf-8")
    settings = dict(imgsz=1280, epochs=args.epochs, batch=args.batch, workers=args.workers,
                    device=device, seed=args.seed, deterministic=True, amp=True, save=True,
                    save_period=2, project=str(output), name="train", exist_ok=True)
    (output / "training.json").write_text(json.dumps({
        "ultralytics": ultralytics.__version__, "data": str(data_file),
        "dataYamlSha256": hashlib.sha256(data_file.read_bytes()).hexdigest(),
        "groupManifestSha256": hashlib.sha256(group_manifest.read_bytes()).hexdigest() if group_manifest.is_file() else None,
        "weights": args.weights, **settings}, indent=2), encoding="utf-8")

    best_epoch = None
    if args.status_file:
        batch = 0
        pending_epoch = None
        last_update = 0.0

        def model_saved(trainer):
            nonlocal best_epoch
            # Ultralytics writes best.pt on fitness ties too, including a score of zero.
            if trainer.best_fitness == trainer.fitness:
                best_epoch = trainer.epoch + 1

        def epoch_start(trainer):
            nonlocal batch, pending_epoch
            batch = 0
            pending_epoch = trainer.epoch + 1
            report(state="RUNNING", epoch=trainer.epoch + 1, batch=0,
                   batches=len(trainer.train_loader), device=str(trainer.device))

        def batch_end(trainer):
            nonlocal batch, last_update
            batch += 1
            now = time.monotonic()
            if now - last_update >= 2 or batch == len(trainer.train_loader):
                report(batch=batch)
                last_update = now

        def epoch_end(trainer):
            nonlocal pending_epoch
            # Ultralytics also calls this hook after revalidating best.pt.
            if pending_epoch is None:
                return
            metrics = validation_metrics(trainer.metrics)
            loss = trainer.label_loss_items(trainer.tloss).get("train/box_loss")
            if loss is not None and math.isfinite(float(loss)):
                metrics["train/box_loss"] = float(loss)
            report(completed=pending_epoch, metrics=metrics)
            pending_epoch = None

        model.add_callback("on_model_save", model_saved)
        model.add_callback("on_train_epoch_start", epoch_start)
        model.add_callback("on_train_batch_end", batch_end)
        model.add_callback("on_fit_epoch_end", epoch_end)
    result = model.train(data=str(effective), **settings)
    best = output / "train/weights/best.pt"
    if not best.is_file():
        raise RuntimeError("训练结束但未生成 best.pt，请检查训练日志")
    # The final validator evaluates best.pt. Keep the last training epoch's metrics separate.
    final_validation = getattr(result, "results_dict", result) or {}
    report(state="COMPLETED", weights=str(best), bestEpoch=best_epoch,
           bestMetrics=validation_metrics(final_validation))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data", required=True, type=Path)
    parser.add_argument("--weights", default="yolo26n.pt")
    parser.add_argument("--output", type=Path, default=Path("runs/insulator"))
    parser.add_argument("--epochs", type=int, default=50)
    parser.add_argument("--batch", type=int, default=4)
    parser.add_argument("--workers", type=int, default=2)
    parser.add_argument("--device", default="0")
    parser.add_argument("--status-file", type=Path, help="Publish progress for the desktop application")
    parser.add_argument("--seed", type=int, default=20261226)
    args = parser.parse_args()
    if args.epochs < 1 or args.batch < 1:
        parser.error("epochs and batch must be positive")
    state = {}
    def report(**changes):
        if args.status_file:
            state.update(changes)
            temporary = args.status_file.with_suffix(".tmp")
            temporary.write_text(json.dumps(state, ensure_ascii=False), encoding="utf-8")
            os.replace(temporary, args.status_file)
    try:
        report(state="STARTING")
        train(args, report)
    except Exception as error:
        report(state="FAILED", error=str(error))
        raise


if __name__ == "__main__":
    main()

