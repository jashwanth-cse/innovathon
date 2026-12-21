"""Generate the fictional, self-contained AccessPath venue pack. Standard library only."""

import json
import math
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "app/src/main/assets/campus.accesspack"

nodes = [
    ("entrance", "Main entrance", 5, 18, "entrance"),
    ("west", "West junction", 15, 18, None),
    ("center", "Central junction", 25, 18, None),
    ("east", "East junction", 35, 18, None),
    ("north_west", "North west corridor", 15, 8, None),
    ("north_center", "North corridor", 25, 8, None),
    ("north_east", "North east corridor", 35, 8, None),
    ("library", "Library", 44, 10, "library"),
    ("south_west", "South west corridor", 15, 27, None),
    ("south_center", "South corridor", 25, 27, None),
    ("south_east", "South east corridor", 35, 27, None),
    ("restroom", "Restroom", 44, 27, "restroom"),
    ("steps", "Split-level steps", 28, 23, None),
]

node_map = {row[0]: row for row in nodes}

edge_specs = [
    ("entrance", "west", []), ("west", "center", []),
    ("center", "east", ["narrow passage"]), ("east", "library", []),
    ("west", "north_west", []), ("north_west", "north_center", []),
    ("north_center", "north_east", []), ("north_east", "library", []),
    ("center", "north_center", []), ("north_east", "east", []),
    ("west", "south_west", []), ("south_west", "south_center", []),
    ("south_center", "south_east", []), ("south_east", "restroom", []),
    ("center", "south_center", []), ("east", "south_east", []),
    ("center", "steps", ["stairs"]), ("steps", "restroom", ["stairs"]),
]

edges = []
for a, b, hazards in edge_specs:
    start, end = node_map[a], node_map[b]
    length = round(math.hypot(start[2] - end[2], start[3] - end[3]), 2)
    edges.append({"id": f"{a}|{b}", "from": a, "to": b, "length_m": length,
                  "hazards": hazards, "accessible": not hazards})

rooms = [
    {"id": "library_room", "label": "LIBRARY", "x": 38, "y": 2, "width": 10, "height": 7, "kind": "library"},
    {"id": "restroom_room", "label": "RESTROOM", "x": 39, "y": 28, "width": 9, "height": 5, "kind": "restroom"},
    {"id": "lab_room", "label": "LEARNING LAB", "x": 2, "y": 2, "width": 11, "height": 8, "kind": "room"},
    {"id": "office_room", "label": "OFFICES", "x": 2, "y": 25, "width": 11, "height": 8, "kind": "room"},
    {"id": "studio_room", "label": "STUDIO", "x": 27, "y": 28, "width": 8, "height": 5, "kind": "room"},
]

svg_parts = [
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 35" role="img" aria-label="Fictional sample campus ground floor">',
    '<rect width="50" height="35" rx="2" fill="#ECFEFF"/>',
]
for room in rooms:
    svg_parts.append(f'<rect x="{room["x"]}" y="{room["y"]}" width="{room["width"]}" height="{room["height"]}" rx="1" fill="#FFFFFF" stroke="#0891B2" stroke-width=".22"/>')
    svg_parts.append(f'<text x="{room["x"] + room["width"] / 2}" y="{room["y"] + room["height"] / 2}" text-anchor="middle" font-family="sans-serif" font-size=".8" fill="#164E63">{room["label"]}</text>')
for edge in edges:
    a, b = node_map[edge["from"]], node_map[edge["to"]]
    color = "#B45309" if edge["hazards"] else "#9ADCEB"
    dash = ' stroke-dasharray=".5 .35"' if edge["hazards"] else ""
    svg_parts.append(f'<line x1="{a[2]}" y1="{a[3]}" x2="{b[2]}" y2="{b[3]}" stroke="{color}" stroke-width="1.3" stroke-linecap="round"{dash}/>')
svg_parts.append('<text x="2" y="17" font-family="sans-serif" font-size="1" fill="#164E63">ENTRANCE</text>')
svg_parts.append('<text x="28" y="22" font-family="sans-serif" font-size=".9" fill="#B45309">STEPS</text>')
svg_parts.append('</svg>')

pack = {
    "schema_version": 1,
    "id": "sample_campus_ground",
    "name": "AccessPath Sample Campus",
    "source": "FICTIONAL_DEMONSTRATION",
    "disclaimer": "Fictional campus. Distances, hazards and accessibility are illustrative. Position is simulated; do not follow this map as a real route.",
    "coordinate_system": {"unit": "metre", "origin": "top-left", "width": 50, "height": 35, "north": "up"},
    "floors": [{"id": "ground", "name": "Ground floor", "elevation_m": 0}],
    "nodes": [{"id": id_, "name": name, "floor": "ground", "x": x, "y": y, "facility": facility} for id_, name, x, y, facility in nodes],
    "edges": edges,
    "rooms": rooms,
    "checkpoints": [{"id": "entrance_qr", "node": "entrance", "kind": "future_qr", "verified": False}],
    "floor_svg": "".join(svg_parts),
}

OUTPUT.parent.mkdir(parents=True, exist_ok=True)
OUTPUT.write_text(json.dumps(pack, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
print(f"wrote {OUTPUT.relative_to(ROOT)} ({OUTPUT.stat().st_size} bytes)")
