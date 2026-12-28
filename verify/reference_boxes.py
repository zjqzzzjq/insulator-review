"""Capture Ultralytics CPU predictions for comparison with the Java ONNX detector."""
import argparse
import hashlib
import json
from pathlib import Path

from ultralytics import YOLO


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model", required=True, type=Path)
    parser.add_argument("--image", required=True, type=Path)
    parser.add_argument("--score", default=.25, type=float)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    prediction, = YOLO(str(args.model), task="detect").predict(
        str(args.image), device="cpu", imgsz=1280, rect=False, conf=args.score, iou=.45, verbose=False)
    boxes = [{"xyxy": xyxy, "score": score} for xyxy, score in
             zip(prediction.boxes.xyxy.tolist(), prediction.boxes.conf.tolist())]
    if not boxes:
        raise ValueError("No boxes at this threshold; use a positive example for a coordinate comparison")
    result = {"modelSha256": hashlib.sha256(args.model.read_bytes()).hexdigest(),
              "imageSha256": hashlib.sha256(args.image.read_bytes()).hexdigest(),
              "scoreThreshold": args.score, "iouThreshold": .45, "boxes": boxes}
    args.output.write_text(json.dumps(result, indent=2), encoding="utf-8")
    print(f"Saved {len(boxes)} reference boxes to {args.output}")


if __name__ == "__main__":
    main()
