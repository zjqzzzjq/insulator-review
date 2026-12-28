#!/usr/bin/env python3
"""Measure an Ultralytics checkpoint on the recorded, held-out CPLID split."""

from __future__ import annotations

import argparse
import hashlib
import json
import platform
import statistics
import time
from datetime import datetime, timezone
from pathlib import Path

from PIL import Image


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def iou_xyxy(a, b) -> float:
    x1, y1 = max(a[0], b[0]), max(a[1], b[1])
    x2, y2 = min(a[2], b[2]), min(a[3], b[3])
    intersection = max(0.0, x2 - x1) * max(0.0, y2 - y1)
    area_a = max(0.0, a[2] - a[0]) * max(0.0, a[3] - a[1])
    area_b = max(0.0, b[2] - b[0]) * max(0.0, b[3] - b[1])
    union = area_a + area_b - intersection
    return intersection / union if union > 0 else 0.0


def label_xyxy(path: Path, width: int, height: int) -> list[tuple[float, float, float, float]]:
    if not path.exists():
        raise FileNotFoundError(f"missing YOLO label: {path}")
    result = []
    for line_no, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        parts = line.split()
        if len(parts) != 5 or parts[0] != "0":
            raise ValueError(f"{path}:{line_no}: expected a single-class YOLO row")
        _, cx, cy, bw, bh = map(float, parts)
        if not (0 <= cx <= 1 and 0 <= cy <= 1 and 0 < bw <= 1 and 0 < bh <= 1):
            raise ValueError(f"{path}:{line_no}: normalized box outside the valid range")
        result.append(((cx - bw / 2) * width, (cy - bh / 2) * height,
                       (cx + bw / 2) * width, (cy + bh / 2) * height))
    return result


def count_predictions(predicted, truth, iou_threshold: float = 0.5) -> tuple[int, int, int]:
    ordered = sorted(predicted, key=lambda item: item[0], reverse=True)
    matched: set[int] = set()
    tp = 0
    for _, box in ordered:
        candidates = [(iou_xyxy(box, target), index) for index, target in enumerate(truth)
                      if index not in matched]
        if candidates:
            overlap, index = max(candidates)
            if overlap >= iou_threshold:
                matched.add(index)
                tp += 1
    return tp, len(ordered) - tp, len(truth) - tp


def evaluate(weights: Path, data_yaml: Path, split: str, output: Path,
             imgsz: int = 1280, conf: float = 0.25, iou: float = 0.45,
             warmup: int = 5, cpu_threads: int = 0) -> dict:
    """Run true CPU inference and compute one-class AP50 and the fixed operating point."""
    try:
        from ultralytics import YOLO
        import torch
    except ImportError as exc:
        raise RuntimeError("evaluation requires the project Python requirements, including ultralytics and torch") from exc
    if not weights.is_file():
        raise FileNotFoundError(f"checkpoint not found: {weights}")
    if not data_yaml.is_file():
        raise FileNotFoundError(f"dataset YAML not found: {data_yaml}")
    if split not in {"val", "test"}:
        raise ValueError("split must be val or test")
    if cpu_threads:
        torch.set_num_threads(cpu_threads)
    model = YOLO(str(weights))
    dataset_root = data_yaml.resolve().parent
    image_paths = sorted((dataset_root / "images" / split).glob("*"))
    if not image_paths:
        raise ValueError(f"the {split} split contains no images")
    manifest_path = dataset_root / "manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    records_by_file = {row["image_file"]: row for row in manifest["images"] if row.get("image_file")}

    # AP50 uses an intentionally low confidence threshold so that the PR curve
    # retains low-score predictions. The fixed operating point is measured below.
    ap = model.val(data=str(data_yaml), split=split, imgsz=imgsz, batch=1, device="cpu",
                   conf=0.001, iou=iou, plots=False, save=False, verbose=False,
                   workers=0, max_det=3000)
    if ap.box.nc != 1:
        raise ValueError(f"expected exactly one detection class, got {ap.box.nc}")
    map50 = float(ap.box.ap50[0])

    predictions = model.predict(source=[str(path) for path in image_paths], imgsz=imgsz,
                                device="cpu", conf=conf, iou=iou, max_det=3000,
                                verbose=False, stream=False)
    if len(predictions) != len(image_paths):
        raise RuntimeError("inference did not return one result for every split image")
    total_tp = total_fp = total_fn = zero_candidate = total_truth = 0
    inference_ms: list[float] = []
    for position, (path, result) in enumerate(zip(image_paths, predictions)):
        height, width = result.orig_shape
        expected_name = f"images/{split}/{path.name}"
        if expected_name not in records_by_file:
            raise ValueError(f"manifest does not contain {expected_name}")
        row = records_by_file[expected_name]
        label_path = dataset_root / row["label_file"]
        truth = label_xyxy(label_path, width, height)
        total_truth += len(truth)
        boxes = result.boxes
        scored = []
        if boxes is not None and len(boxes):
            scored = [(float(score), tuple(map(float, box)))
                      for score, box, cls in zip(boxes.conf.cpu().tolist(), boxes.xyxy.cpu().tolist(),
                                                 boxes.cls.cpu().tolist()) if int(cls) == 0]
        if not scored:
            zero_candidate += 1
        tp, fp, fn = count_predictions(scored, truth)
        total_tp += tp
        total_fp += fp
        total_fn += fn
        if position >= warmup and result.speed.get("inference") is not None:
            inference_ms.append(float(result.speed["inference"]))
    precision = total_tp / (total_tp + total_fp) if total_tp + total_fp else 0.0
    recall = total_tp / (total_tp + total_fn) if total_tp + total_fn else 0.0

    result = {
        "evaluated_at_utc": datetime.now(timezone.utc).isoformat(),
        "dataset": manifest.get("dataset", "unknown"), "split": split,
        "class_name": "insulator_string", "class_code": "STRING",
        "num_images": len(image_paths), "num_ground_truth_boxes": total_truth,
        "weights_path": str(weights.resolve()), "weights_sha256": sha256_file(weights),
        "data_yaml_path": str(data_yaml.resolve()), "imgsz": imgsz,
        "device": "cpu", "platform": platform.platform(),
        "metrics": {"map50": map50, "precision_at_conf": conf, "precision": precision,
                    "recall": recall, "nms_iou": iou,
                    "zero_candidate_image_rate": zero_candidate / len(image_paths),
                    "zero_candidate_images": zero_candidate,
                    "python_inference_ms_median": statistics.median(inference_ms) if inference_ms else None,
                    "python_inference_ms_samples_after_warmup": len(inference_ms),
                    "java_cpu_end_to_end_ms_median": None},
        "metric_scope": {
            "map50": "Ultralytics validation on this explicitly recorded split with conf=0.001 and IoU=0.45",
            "precision_recall_zero_candidate": "image-level greedy one-class matching at conf=0.25 by default and IoU=0.5; recall includes every ground-truth box",
            "python_latency": "Ultralytics per-image model inference time on CPU; excludes upload and full Java image decode-to-original-coordinate pipeline",
            "java_cpu_end_to_end_ms_median": "not measured; record a Java-host run before making claims about system CPU latency",
        },
    }
    output.mkdir(parents=True, exist_ok=True)
    metrics_path = output / "metrics.json"
    metrics_path.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    m = result["metrics"]
    report = (f"# 模型评估\n\n- 数据集：{result['dataset']}\n- 集合：{split}\n"
              f"- 模型 SHA-256：`{result['weights_sha256']}`\n- 图片数：{len(image_paths)}\n"
              f"- 标注框数：{total_truth}\n- 输入尺寸：{imgsz}\n"
              f"- 设备：CPU\n- AP@0.5：{map50:.6f}\n- P（conf={conf:g}）：{precision:.6f}\n"
              f"- R（conf={conf:g}）：{recall:.6f}\n- 零候选图片占比：{zero_candidate / len(image_paths):.6f}\n"
              f"- Python CPU 单图模型推理耗时中位数（毫秒）："
              f"{statistics.median(inference_ms):.3f}\n" if inference_ms else
              f"# 模型评估\n\n- 数据集：{result['dataset']}\n- 集合：{split}\n"
              f"- 模型 SHA-256：`{result['weights_sha256']}`\n- 图片数：{len(image_paths)}\n"
              f"- 标注框数：{total_truth}\n- 输入尺寸：{imgsz}\n- 设备：CPU\n"
              f"- AP@0.5：{map50:.6f}\n- P（conf={conf:g}）：{precision:.6f}\n"
              f"- R（conf={conf:g}）：{recall:.6f}\n- 零候选图片占比：{zero_candidate / len(image_paths):.6f}\n"
              "- Python CPU 单图模型推理耗时中位数（毫秒）：样本不足预热数，未报告。\n")
    report += "- Java CPU 解码至原图坐标端到端耗时：未测量。\n\n"
    report += "指标由 `python/evaluate.py` 实测生成。AP@0.5 来自低置信度 PR 曲线；P/R 和零候选率来自固定置信度工作点。仅在留出 test 集报告，不用它选择模型。\n"
    (output / "metrics.md").write_text(report, encoding="utf-8")
    print(json.dumps({"metrics_json": str(metrics_path.resolve()), "metrics_md": str((output / "metrics.md").resolve()), **m},
                     ensure_ascii=False, indent=2))
    return result


def main() -> None:
    project_python = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("weights", type=Path, help="real trained .pt or supported ONNX weights")
    parser.add_argument("--data", type=Path, default=project_python / "dataset" / "data.yaml")
    parser.add_argument("--split", choices=("val", "test"), default="test",
                        help="use val for model selection; use test once for the final holdout report")
    parser.add_argument("--output-dir", type=Path, default=project_python / "output")
    parser.add_argument("--imgsz", type=int, default=1280)
    parser.add_argument("--conf", type=float, default=0.25)
    parser.add_argument("--iou", type=float, default=0.45)
    parser.add_argument("--warmup", type=int, default=5)
    parser.add_argument("--cpu-threads", type=int, default=0)
    args = parser.parse_args()
    evaluate(args.weights, args.data, args.split, args.output_dir, args.imgsz,
             args.conf, args.iou, args.warmup, args.cpu_threads)


if __name__ == "__main__":
    main()
