"""Convert the supplied SRIT KML to a disconnected-safe geographic venue pack.

Only the explicitly user-confirmed 3.9 m CSE connection is added to the KML lines.
POIs are projected onto mapped paths as approach points, never claimed entrances.
"""

import hashlib
import json
import math
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "data/srit/Map.kml"
ASSETS = ROOT / "app/src/main/assets"
NS = {"k": "http://www.opengis.net/kml/2.2"}


def metres(a, b):
    latitude = math.radians((a[1] + b[1]) / 2)
    return 111_195 * math.hypot((a[0] - b[0]) * math.cos(latitude), a[1] - b[1])


def identifier(name):
    return re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")


root = ET.parse(SOURCE).getroot()
places, paths = [], []
for element in root.findall(".//k:Placemark", NS):
    name = element.findtext("k:name", default="", namespaces=NS).strip()
    coordinates = element.find(".//k:coordinates", NS)
    if coordinates is None:
        continue
    points = [tuple(map(float, item.split(",")[:2])) for item in coordinates.text.split()]
    if element.find("k:Point", NS) is not None:
        places.append((name, points[0]))
    elif element.find("k:LineString", NS) is not None:
        paths.append((name, points))
assert len(places) == 8 and len(paths) == 7, "Unexpected KML geometry count"

all_points = [point for _, geometry in places + paths for point in (geometry if isinstance(geometry, list) else [geometry])]
west, east = min(p[0] for p in all_points), max(p[0] for p in all_points)
south, north = min(p[1] for p in all_points), max(p[1] for p in all_points)
mid_lat = math.radians((north + south) / 2)
scale_x, scale_y = 111_195 * math.cos(mid_lat), 111_195
margin = 15.0


def local(point):
    return ((point[0] - west) * scale_x + margin, (north - point[1]) * scale_y + margin)


def closest_on_segment(point, a, b):
    px, py = local(point)
    ax, ay = local(a)
    bx, by = local(b)
    dx, dy = bx - ax, by - ay
    t = max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy)))
    projected = (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)
    return metres(point, projected), t, projected


segments = [(name, index, a, b) for name, line in paths for index, (a, b) in enumerate(zip(line, line[1:]))]
splits = {(name, index): [(0.0, a, None), (1.0, b, None)] for name, index, a, b in segments}
poi_metadata = []
for name, point in places:
    best = min(((*closest_on_segment(point, a, b), path, index) for path, index, a, b in segments), key=lambda item: item[0])
    distance, t, projected, path, index = best
    poi_id = "poi_" + identifier(name)
    splits[(path, index)].append((t, projected, poi_id))
    poi_metadata.append({"id": poi_id, "name": name, "coordinate": list(point), "approach_coordinate": list(projected),
                         "approach_offset_m": round(distance, 2), "entrance_verified": False})

nodes, edges = [], []


def node_for(point, preferred=None):
    x, y = local(point)
    for node in nodes:
        if math.hypot(node["x"] - x, node["y"] - y) < 0.5:
            return node["id"]
    node_id = preferred or f"junction_{len(nodes)}"
    nodes.append({"id": node_id, "name": preferred.replace("poi_", "").replace("_", " ").title() if preferred else "Path junction",
                  "floor": "ground", "x": round(x, 4), "y": round(y, 4), "facility": preferred.replace("poi_", "") if preferred else None})
    return node_id


for path, index, _, _ in segments:
    ordered = sorted(splits[(path, index)], key=lambda part: part[0])
    for (_, start, start_id), (_, end, end_id) in zip(ordered, ordered[1:]):
        length = metres(start, end)
        if length < 0.05:
            continue
        a, b = node_for(start, start_id), node_for(end, end_id)
        if a != b:
            edges.append({"id": f"path_{len(edges)}", "from": a, "to": b, "length_m": round(length, 3),
                          "hazards": [], "accessible": False, "source_path": path, "walkable_source": "KML"})

# The two KML endpoints are 3.9 m apart; the user explicitly confirmed a walkway.
left = paths[2][1][-1]   # Hostel-CSE-dept end
right = paths[3][1][0]  # CSE dept-Main Stage start
gap = metres(left, right)
assert 3.0 < gap < 5.0, f"Unexpected gap: {gap}"
edges.append({"id": "confirmed_cse_connection", "from": node_for(left), "to": node_for(right),
              "length_m": round(gap, 3), "hazards": [], "accessible": False,
              "walkable_source": "USER_CONFIRMED_2026-12-22", "source_path": "CSE walkway connection"})

for poi in poi_metadata:
    point = tuple(poi["approach_coordinate"])
    poi["approach_node"] = node_for(point)

pack = {"schema_version": 1, "id": "srit_ground", "name": "SRIT Campus", "source": "USER_SUPPLIED_KML",
        "source_sha256": hashlib.sha256(SOURCE.read_bytes()).hexdigest(),
        "disclaimer": "GPS route follows the supplied walking paths. Entrances and accessibility attributes have not been surveyed.",
        "coordinate_system": {"unit": "metre", "origin": "top-left", "width": round((east - west) * scale_x + 2 * margin, 3),
                              "height": round((north - south) * scale_y + 2 * margin, 3), "north": "up",
                              "geo_origin_lon": west, "geo_origin_lat": north, "metres_per_degree_lon": scale_x,
                              "metres_per_degree_lat": scale_y, "margin_m": margin},
        "floors": [{"id": "ground", "name": "Outdoor campus", "elevation_m": 0}], "nodes": nodes, "edges": edges,
        "pois": poi_metadata, "rooms": [], "floor_svg": '<svg xmlns="http://www.w3.org/2000/svg"/>'}

features = []
for name, line in paths:
    features.append({"type": "Feature", "properties": {"name": name, "kind": "walkway", "source": "KML"},
                     "geometry": {"type": "LineString", "coordinates": [list(p) for p in line]}})
features.append({"type": "Feature", "properties": {"name": "CSE walkway connection", "kind": "walkway", "source": "USER_CONFIRMED"},
                 "geometry": {"type": "LineString", "coordinates": [list(left), list(right)]}})
for poi in poi_metadata:
    features.append({"type": "Feature", "properties": {"name": poi["name"], "kind": "place", "entrance_verified": False},
                     "geometry": {"type": "Point", "coordinates": poi["coordinate"]}})

ASSETS.mkdir(parents=True, exist_ok=True)
(ASSETS / "srit.accesspack").write_text(json.dumps(pack, indent=2) + "\n", encoding="utf-8")
(ASSETS / "srit-campus.geojson").write_text(json.dumps({"type": "FeatureCollection", "features": features}, indent=2) + "\n", encoding="utf-8")

visited = {nodes[0]["id"]}
while True:
    next_visited = visited | {edge["to"] for edge in edges if edge["from"] in visited} | {edge["from"] for edge in edges if edge["to"] in visited}
    if next_visited == visited:
        break
    visited = next_visited
assert len(visited) == len(nodes), f"Disconnected graph: {len(visited)}/{len(nodes)}"
print(f"places={len(places)} paths={len(paths)} original_length_m={sum(metres(a,b) for _,line in paths for a,b in zip(line,line[1:])):.1f}")
print(f"verified_connector_m={gap:.1f} nodes={len(nodes)} edges={len(edges)} connected=True")
print("max_poi_offset_m=%.1f entrances_verified=0" % max(p["approach_offset_m"] for p in poi_metadata))
print("source_sha256=" + pack["source_sha256"])
