"""Writes a small test model for the album (C): a little house in bright colours, as glTF binary.

    python tools/make_house_glb.py demoapp/src/main/assets/models/house.glb

The model is 1 unit tall (y up, the base at y = 0, centred on x and z); the host scales it.
Bright colours, as dark ones show through on AURA's see-through glasses.
Replace it with real models (any .glb under assets/models/, under 500 kB) for the demo.
"""
import json
import struct
import sys


def box(x0, y0, z0, x1, y1, z1):
    """Flat-shaded faces of a box: (positions, normals, indices)."""
    faces = [
        ((x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1), (0, 0, 1)),
        ((x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0), (0, 0, -1)),
        ((x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1), (1, 0, 0)),
        ((x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0), (-1, 0, 0)),
        ((x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0), (0, 1, 0)),
        ((x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1), (0, -1, 0)),
    ]
    return quads(faces)


def quads(faces):
    pos, nrm, idx = [], [], []
    for a, b, c, d, n in faces:
        base = len(pos)
        pos += [a, b, c, d]
        nrm += [n] * 4
        idx += [base, base + 1, base + 2, base, base + 2, base + 3]
    return pos, nrm, idx


def roof(x0, x1, y0, y1, z0, z1, overhang):
    """A gable roof over the box's top: two slopes and two triangular ends."""
    xm = (x0 + x1) / 2
    x0, x1, z0, z1 = x0 - overhang, x1 + overhang, z0 - overhang, z1 + overhang
    h, w = y1 - y0, (x1 - x0) / 2
    length = (h * h + w * w) ** 0.5
    nl = (-h / length, w / length, 0)
    nr = (h / length, w / length, 0)
    slopes = [
        ((x0, y0, z1), (xm, y1, z1), (xm, y1, z0), (x0, y0, z0), nl),
        ((xm, y1, z1), (x1, y0, z1), (x1, y0, z0), (xm, y1, z0), nr),
    ]
    pos, nrm, idx = quads(slopes)
    for z, n, order in ((z1, (0, 0, 1), (0, 1, 2)), (z0, (0, 0, -1), (0, 2, 1))):
        tri = [(x0, y0, z), (x1, y0, z), (xm, y1, z)]
        base = len(pos)
        pos += tri
        nrm += [n] * 3
        idx += [base + order[0], base + order[1], base + order[2]]
    return pos, nrm, idx


def main(out):
    parts = [
        # (geometry, colour)
        (box(-0.4, 0.0, -0.35, 0.4, 0.55, 0.35), (1.0, 0.93, 0.75, 1)),     # walls, cream
        (roof(-0.4, 0.4, 0.55, 1.0, -0.35, 0.35, 0.06), (0.95, 0.35, 0.3, 1)),  # roof, red
        (box(-0.1, 0.0, 0.35, 0.1, 0.32, 0.37), (0.35, 0.6, 1.0, 1)),       # door, blue
        (box(0.2, 0.25, 0.35, 0.33, 0.4, 0.37), (0.55, 0.9, 1.0, 1)),       # window
        (box(-0.33, 0.25, 0.35, -0.2, 0.4, 0.37), (0.55, 0.9, 1.0, 1)),     # window
        (box(-0.6, -0.04, -0.55, 0.6, 0.0, 0.55), (0.45, 0.85, 0.45, 1)),   # lawn, green
    ]
    # Put the lawn's bottom at y = 0 and scale to 1 unit tall
    all_y = [p[1] for g, _ in parts for p in g[0]]
    y_min, y_max = min(all_y), max(all_y)
    s = 1.0 / (y_max - y_min)

    blob = bytearray()
    views, accessors, primitives, materials = [], [], [], []

    def add_view(data, target):
        while len(blob) % 4:
            blob.append(0)
        views.append({"buffer": 0, "byteOffset": len(blob), "byteLength": len(data), "target": target})
        blob.extend(data)
        return len(views) - 1

    for (pos, nrm, idx), colour in parts:
        pos = [((x) * s, (y - y_min) * s, z * s) for x, y, z in pos]
        pv = add_view(b"".join(struct.pack("<3f", *p) for p in pos), 34962)
        nv = add_view(b"".join(struct.pack("<3f", *n) for n in nrm), 34962)
        iv = add_view(b"".join(struct.pack("<H", i) for i in idx), 34963)
        mins = [min(p[k] for p in pos) for k in range(3)]
        maxs = [max(p[k] for p in pos) for k in range(3)]
        accessors.append({"bufferView": pv, "componentType": 5126, "count": len(pos), "type": "VEC3", "min": mins, "max": maxs})
        accessors.append({"bufferView": nv, "componentType": 5126, "count": len(nrm), "type": "VEC3"})
        accessors.append({"bufferView": iv, "componentType": 5123, "count": len(idx), "type": "SCALAR"})
        materials.append({"pbrMetallicRoughness": {"baseColorFactor": list(colour), "metallicFactor": 0.0, "roughnessFactor": 0.8}})
        a = len(accessors)
        primitives.append({"attributes": {"POSITION": a - 3, "NORMAL": a - 2}, "indices": a - 1, "material": len(materials) - 1})

    while len(blob) % 4:
        blob.append(0)
    gltf = {
        "asset": {"version": "2.0", "generator": "PuckPhone make_house_glb.py"},
        "scene": 0,
        "scenes": [{"nodes": [0]}],
        "nodes": [{"mesh": 0, "name": "house"}],
        "meshes": [{"primitives": primitives}],
        "materials": materials,
        "accessors": accessors,
        "bufferViews": views,
        "buffers": [{"byteLength": len(blob)}],
    }
    js = json.dumps(gltf, separators=(",", ":")).encode()
    js += b" " * ((4 - len(js) % 4) % 4)
    body = struct.pack("<II", len(js), 0x4E4F534A) + js + struct.pack("<II", len(blob), 0x004E4942) + bytes(blob)
    with open(out, "wb") as f:
        f.write(struct.pack("<III", 0x46546C67, 2, 12 + len(body)) + body)
    print(f"{out}: {12 + len(body)} bytes, {len(primitives)} parts")


if __name__ == "__main__":
    main(sys.argv[1])
