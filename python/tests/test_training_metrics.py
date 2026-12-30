import sys
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from checkpoint_metrics import checkpoint_metrics
from train_yolo import train


MAP50 = "metrics/mAP50(B)"


class TrainingMetricsTests(unittest.TestCase):
    def test_saved_weight_and_final_validation_are_separate_from_last_epoch(self):
        callbacks = {}

        def simulate_training(project, **settings):
            trainer = SimpleNamespace(train_loader=[1], device="cpu", tloss=0.3,
                                      label_loss_items=lambda loss: {"train/box_loss": loss})
            # Fitness ties overwrite best.pt. The last epoch has higher AP50 but lower fitness.
            for epoch, fitness, score in [(0, 0.5, 0.7), (1, 0.5, 0.8), (2, 0.4, 0.9)]:
                trainer.epoch = epoch
                trainer.best_fitness, trainer.fitness = 0.5, fitness
                trainer.metrics = {MAP50: score}
                callbacks["on_train_epoch_start"](trainer)
                callbacks["on_model_save"](trainer)
                callbacks["on_fit_epoch_end"](trainer)
            best = Path(project) / "train/weights/best.pt"
            best.parent.mkdir(parents=True)
            best.touch()
            trainer.epoch += 1
            trainer.metrics = {MAP50: 0.8000009}
            callbacks["on_fit_epoch_end"](trainer)
            return SimpleNamespace(results_dict=trainer.metrics)

        model = SimpleNamespace(add_callback=callbacks.__setitem__, train=simulate_training)
        fake_yolo = SimpleNamespace(__version__="test", YOLO=lambda weights: model)
        status = {}
        with tempfile.TemporaryDirectory() as directory, patch.dict(
            sys.modules, {"ultralytics": fake_yolo, "torch": SimpleNamespace()}
        ):
            root = Path(directory)
            data = root / "data.yaml"
            data.write_text("names: [insulator_string]\ntrain: .\nval: .\ntest: .\n", encoding="utf-8")
            args = SimpleNamespace(data=data, device="cpu", weights="model.pt", output=root / "output",
                                   epochs=3, batch=1, workers=0, seed=1, status_file=root / "progress.json")
            train(args, status.update)
        self.assertEqual(status["completed"], 3)
        self.assertEqual(status["metrics"][MAP50], 0.9)
        self.assertEqual(status["bestEpoch"], 2)
        self.assertEqual(status["bestMetrics"], {MAP50: 0.8000009})

    def test_legacy_checkpoint_preserves_small_scores_and_avoids_guessing(self):
        history = {"epoch": [1, 2, 3], MAP50: [0.00002, 0.1, 0.2]}
        checkpoint = {"epoch": -1, "train_metrics": {MAP50: 0.00002}, "train_results": history}
        self.assertEqual(checkpoint_metrics(checkpoint), {"bestMetrics": {MAP50: 0.00002}, "bestEpoch": 1})
        history[MAP50][1] = 0.00002
        self.assertIsNone(checkpoint_metrics(checkpoint)["bestEpoch"])
        self.assertEqual(checkpoint_metrics({"train_results": history}), {"bestMetrics": {}, "bestEpoch": None})
        self.assertEqual(checkpoint_metrics({"epoch": 2, "train_metrics": {MAP50: 0.0}}),
                         {"bestMetrics": {MAP50: 0.0}, "bestEpoch": 3})


if __name__ == "__main__":
    unittest.main()
