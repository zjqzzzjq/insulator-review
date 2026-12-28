import json
import random
import tempfile
import unittest
from pathlib import Path

from PIL import Image, ImageDraw

from prepare_dataset import convert_voc, prepare_dataset, split_groups


class DatasetPreparationTests(unittest.TestCase):
    def test_voc_coordinates_use_zero_based_pixel_edges_and_single_class(self):
        xml = """<annotation><size><width>100</width><height>80</height></size>
        <object><name>insulator</name><bndbox><xmin>11</xmin><ymin>21</ymin>
        <xmax>50</xmax><ymax>60</ymax></bndbox></object></annotation>"""
        labels, bad = convert_voc(xml, 100, 80)
        self.assertEqual(bad, 0)
        self.assertEqual(labels, ["0 0.300000 0.500000 0.400000 0.500000"])

    def test_bad_boxes_are_counted_and_omitted(self):
        xml = """<annotation><object><bndbox><xmin>5</xmin><ymin>5</ymin>
        <xmax>4</xmax><ymax>10</ymax></bndbox></object></annotation>"""
        labels, bad = convert_voc(xml, 100, 100)
        self.assertEqual(labels, [])
        self.assertEqual(bad, 1)

    def test_group_assignment_is_repeatable_and_keeps_each_group_in_one_split(self):
        groups = {f"group-{i}": [f"item-{i}"] for i in range(12)}
        first = split_groups(groups, seed=20261226)
        second = split_groups(groups, seed=20261226)
        self.assertEqual(first, second)
        self.assertEqual(set(first.values()), {"train", "val", "test"})
        self.assertEqual(len(first), len(groups))

    def test_conversion_ignores_defect_xml_and_records_unknown_synthetic_as_demo_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "InsulatorDataSet-master"
            normal = root / "Normal_Insulators"
            synthetic = root / "Defective_Insulators"
            for directory in (
                normal / "images", normal / "labels", synthetic / "images",
                synthetic / "labels" / "insulator", synthetic / "labels" / "defect",
            ):
                directory.mkdir(parents=True, exist_ok=True)
            for i in range(12):
                name = f"n{i * 100:03}.jpg"
                image = Image.new("RGB", (64, 48), (80, 110, 140))
                pixels = image.load()
                rng = random.Random(i)
                for y in range(48):
                    for x in range(64):
                        value = rng.randrange(90)
                        pixels[x, y] = (value, (value * 3) % 255, (value * 7) % 255)
                ImageDraw.Draw(image).rectangle((5, 5, 30, 35), fill=(220, 220, 220))
                image.save(normal / "images" / name)
                (normal / "labels" / f"n{i * 100:03}.xml").write_text(
                    "<annotation><object><bndbox><xmin>6</xmin><ymin>6</ymin>"
                    "<xmax>30</xmax><ymax>35</ymax></bndbox></object></annotation>",
                    encoding="utf-8",
                )
            image = Image.new("RGB", (64, 48), "gray")
            image.save(synthetic / "images" / "s000.jpg")
            valid = "<annotation><object><bndbox><xmin>2</xmin><ymin>2</ymin>" \
                    "<xmax>30</xmax><ymax>30</ymax></bndbox></object></annotation>"
            (synthetic / "labels" / "insulator" / "s000.xml").write_text(valid, encoding="utf-8")
            (synthetic / "labels" / "defect" / "s000.xml").write_text(
                "<annotation><object><bndbox><xmin>5</xmin><ymin>5</ymin>"
                "<xmax>15</xmax><ymax>15</ymax></bndbox></object></annotation>", encoding="utf-8")

            out = Path(tmp) / "dataset"
            result = prepare_dataset(root, out)
            records = json.loads((out / "manifest.json").read_text(encoding="utf-8"))["images"]
            self.assertEqual(result["included_images"], 12)
            self.assertEqual(len(records), 13)
            synthetic_row = next(r for r in records if r["source_file"].endswith("s000.jpg"))
            self.assertEqual(synthetic_row["split"], "demo_only")
            self.assertIsNone(synthetic_row["source_image"])
            self.assertFalse(any("defect" in r["source_file"] for r in records))
            for row in records:
                if row["split"] in {"train", "val", "test"}:
                    label = out / "labels" / row["split"] / (Path(row["image_file"]).stem + ".txt")
                    self.assertEqual(label.read_text(encoding="utf-8").split()[0], "0")
            yaml = (out / "data.yaml").read_text(encoding="utf-8")
            self.assertIn("path: .", yaml)
            self.assertIn("names:\n  0: insulator_string", yaml)


if __name__ == "__main__":
    unittest.main()
