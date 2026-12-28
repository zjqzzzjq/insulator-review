"""Export actual YOLO26 checkpoints to raw-candidate ONNX, validate, and record their hashes."""
import argparse
import hashlib
import json
import os
import re
import shutil
import tempfile
from pathlib import Path


def checkpoints(path: Path):
    if path.is_file() and path.suffix == ".pt":
        return [path]
    if path.is_dir():
        def order(file):
            epoch = re.fullmatch(r"epoch(\d+)", file.stem)
            return (0, int(epoch.group(1))) if epoch else (1, file.name)
        files = sorted(path.glob("*.pt"), key=order)
        if files:
            return files
    raise ValueError("Supply a .pt checkpoint or a directory containing checkpoints")


def export_one(source, destination, classes, smoke, records):
    import numpy as np
    import onnx
    import ultralytics
    from ultralytics import YOLO

    # Ultralytics writes beside the input. Isolate each export from training artifacts.
    with tempfile.TemporaryDirectory(dir=destination) as staging:
        local = Path(staging) / source.name
        shutil.copyfile(source, local)
        detector = YOLO(str(local))
        if len(detector.names) != classes:
            raise ValueError(f"{source}: expected {classes} classes, found {len(detector.names)}")
        names = list(detector.names.values()) if isinstance(detector.names, dict) else list(detector.names)
        if classes == 1 and names != ["insulator_string"]:
            raise ValueError(f"{source}: unexpected training class {names}")
        result = Path(detector.export(format="onnx", imgsz=1280, batch=1, opset=17,
                                      dynamic=False, simplify=False, device="cpu", half=False, nms=None))
        graph = onnx.load(str(result))
        onnx.checker.check_model(graph)
        def shape(tensor):
            return [dim.dim_value for dim in tensor.type.tensor_type.shape.dim]
        inputs, outputs = graph.graph.input, graph.graph.output
        expected = [1, 4 + classes, 33600]
        if len(inputs) != 1 or shape(inputs[0]) != [1, 3, 1280, 1280]:
            raise ValueError("Unexpected ONNX input")
        if len(outputs) != 1 or shape(outputs[0]) != expected:
            raise ValueError(f"Expected raw candidates {expected}; check head/exporter version")
        if smoke:
            import onnxruntime as ort
            session = ort.InferenceSession(str(result), providers=["CPUExecutionProvider"])
            prediction, = session.run(None, {inputs[0].name: np.zeros([1, 3, 1280, 1280], np.float32)})
            if list(prediction.shape) != expected or not np.isfinite(prediction).all():
                raise ValueError("CPU inference failed output validation")
        # Export timestamps can change the file hash without changing the weights.
        # Count the same graph from best/last and its epoch checkpoint only once.
        graph_digest = hashlib.sha256(graph.graph.SerializeToString()).hexdigest()
        if graph_digest in records:
            records[graph_digest]["checkpointAliases"].append(source.name)
            return
        digest = hashlib.sha256(result.read_bytes()).hexdigest()
        file = destination / f"{digest}.onnx"
        os.replace(result, file)
        epoch = re.fullmatch(r"epoch(\d+)", source.stem)
        records[graph_digest] = {"checkpoint": source.name, "epochIndex": int(epoch.group(1)) if epoch else None,
                "checkpointAliases": [], "graphSha256": graph_digest,
                "modelVersion": digest[:24], "weightSha256": digest, "file": file.name,
                "inputSize": 1280, "classes": classes, "outputShape": expected,
                "ultralytics": ultralytics.__version__, "map50": None}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--weights", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--classes", type=int, choices=(1, 80), default=1)
    parser.add_argument("--smoke", action="store_true", help="Run an additional CPU forward pass per export")
    parser.add_argument("--min-versions", type=int, default=1)
    args = parser.parse_args()
    files = checkpoints(args.weights)
    args.output.mkdir(parents=True, exist_ok=True)
    records = {}
    for source in files:
        export_one(source, args.output, args.classes, args.smoke, records)
    if len(records) < args.min_versions:
        raise ValueError(f"Only {len(records)} different ONNX artifacts, expected {args.min_versions}")
    manifest = args.output / "versions.json"
    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=args.output, delete=False) as handle:
        json.dump(list(records.values()), handle, ensure_ascii=False, indent=2)
        temporary = handle.name
    os.replace(temporary, manifest)
    print(f"{len(records)} verified model versions: {manifest}")


if __name__ == "__main__":
    main()

