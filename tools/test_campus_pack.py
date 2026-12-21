"""Pack integrity checks, offline and dependency-free."""

import json
import math
import pathlib
import unittest


PACK = pathlib.Path(__file__).resolve().parents[1] / "app/src/main/assets/campus.accesspack"


class CampusPackTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.pack = json.loads(PACK.read_text(encoding="utf-8"))

    def test_schema_and_simulation_label(self):
        self.assertEqual(1, self.pack["schema_version"])
        self.assertEqual("FICTIONAL_DEMONSTRATION", self.pack["source"])
        self.assertIn("simulated", self.pack["disclaimer"].lower())

    def test_graph_references_and_metric_lengths(self):
        nodes = {node["id"]: node for node in self.pack["nodes"]}
        self.assertEqual(len(nodes), len(self.pack["nodes"]))
        for edge in self.pack["edges"]:
            a, b = nodes[edge["from"]], nodes[edge["to"]]
            self.assertGreater(edge["length_m"], 0)
            self.assertAlmostEqual(math.hypot(a["x"] - b["x"], a["y"] - b["y"]), edge["length_m"], delta=0.01)

    def test_facilities_and_hazard_annotations(self):
        facilities = {node["facility"] for node in self.pack["nodes"] if node["facility"]}
        self.assertTrue({"library", "restroom"}.issubset(facilities))
        hazards = {hazard for edge in self.pack["edges"] for hazard in edge["hazards"]}
        self.assertTrue({"stairs", "narrow passage"}.issubset(hazards))
        self.assertTrue(all(not edge["accessible"] for edge in self.pack["edges"] if edge["hazards"]))

    def test_svg_is_self_contained(self):
        svg = self.pack["floor_svg"]
        self.assertTrue(svg.startswith("<svg"))
        for forbidden in ("<script", "href=", "<image", "foreignObject"):
            self.assertNotIn(forbidden, svg)


if __name__ == "__main__":
    unittest.main()
