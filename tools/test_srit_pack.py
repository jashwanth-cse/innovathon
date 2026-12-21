import json
import heapq
import math
import unittest
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets"


class SritPackTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.pack = json.loads((ASSETS / "srit.accesspack").read_text())
        cls.geojson = json.loads((ASSETS / "srit-campus.geojson").read_text())

    def test_source_geometry_preserved(self):
        self.assertEqual(len(self.pack["pois"]), 8)
        self.assertEqual(sum(f["properties"].get("source") == "KML" for f in self.geojson["features"]), 7)
        self.assertEqual(sum(e["walkable_source"].startswith("USER_CONFIRMED") for e in self.pack["edges"]), 1)

    def test_connected_and_no_accessibility_claims(self):
        nodes = {node["id"] for node in self.pack["nodes"]}
        visited = {next(iter(nodes))}
        while True:
            expanded = visited | {e["to"] for e in self.pack["edges"] if e["from"] in visited} | \
                       {e["from"] for e in self.pack["edges"] if e["to"] in visited}
            if expanded == visited:
                break
            visited = expanded
        self.assertEqual(visited, nodes)
        self.assertTrue(all(not e["accessible"] for e in self.pack["edges"]))
        self.assertTrue(all(not p["entrance_verified"] for p in self.pack["pois"]))

    def test_no_invented_entrance_connector(self):
        self.assertTrue(all("approach_node" in p for p in self.pack["pois"]))
        self.assertLess(max(p["approach_offset_m"] for p in self.pack["pois"]), 9)
        self.assertAlmostEqual(next(e["length_m"] for e in self.pack["edges"] if e["id"] == "confirmed_cse_connection"), 3.9, delta=.3)

    def test_mapped_routes_reach_canteen_and_washroom_approaches(self):
        places = {p["name"]: p["approach_node"] for p in self.pack["pois"]}
        origin = places["Sri Ramakrishna Institute of Technology"]
        for destination in ("Canteen", "Washroom"):
            queue, distances = [(0.0, origin)], {origin: 0.0}
            while queue:
                cost, node = heapq.heappop(queue)
                if cost > distances[node]:
                    continue
                for edge in self.pack["edges"]:
                    if node not in (edge["from"], edge["to"]):
                        continue
                    other = edge["to"] if edge["from"] == node else edge["from"]
                    candidate = cost + edge["length_m"]
                    if candidate < distances.get(other, float("inf")):
                        distances[other] = candidate
                        heapq.heappush(queue, (candidate, other))
            self.assertIn(places[destination], distances)
            self.assertGreater(distances[places[destination]], 30.0)


if __name__ == "__main__":
    unittest.main()
