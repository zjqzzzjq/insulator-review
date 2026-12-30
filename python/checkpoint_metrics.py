"""Read validation metrics embedded in an existing local Ultralytics checkpoint."""
import argparse
import json
import sys
from contextlib import redirect_stdout
from pathlib import Path

from train_yolo import validation_metrics


def checkpoint_metrics(checkpoint):
    scores = validation_metrics(checkpoint.get("train_metrics") or {})
    epoch = checkpoint.get("epoch", -1)
    if epoch >= 0:
        return {"bestMetrics": scores, "bestEpoch": epoch + 1}

    # After stripping the optimizer, best.pt contains epoch=-1 and the entire run's
    # CSV history. Only a unique match to its own saved metrics identifies the epoch.
    history = checkpoint.get("train_results") or {}
    epochs = history.get("epoch", [])
    fields = [key for key in scores if key in history and len(history[key]) == len(epochs)]
    matches = []
    if fields:
        for index, number in enumerate(epochs):
            if all(history[key][index] == float(format(scores[key], ".6g")) for key in fields):
                matches.append(int(number))
    return {"bestMetrics": scores, "bestEpoch": matches[0] if len(matches) == 1 else None}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--weights", type=Path, required=True)
    args = parser.parse_args()
    if args.weights.suffix.lower() != ".pt" or not args.weights.is_file():
        parser.error("Expected an existing local .pt checkpoint")
    with redirect_stdout(sys.stderr):
        from ultralytics import YOLO

        model = YOLO(str(args.weights.resolve()))
        if model.names != {0: "insulator_string"}:
            raise ValueError("Expected the single-class insulator_string model")
        result = checkpoint_metrics(model.ckpt)
    print(json.dumps(result, allow_nan=False))


if __name__ == "__main__":
    main()
