#!/usr/bin/env python3
"""Regenera o recurso Java a partir do YAML fixado. Requer PyYAML apenas para regenerar."""
import hashlib
import json
from pathlib import Path
import yaml

root = Path(__file__).resolve().parents[1]
raw = (root / "docs/asyncapi.yaml").read_bytes()
assert hashlib.sha256(raw).hexdigest() == "4ac884c4ea62ff68ce612bb8ce4030e40c1c497f7f3647703b07c2cd27a7d6fc"
doc = yaml.safe_load(raw)
artifact = {
    "version": doc["info"]["version"],
    "sha256": hashlib.sha256(raw).hexdigest(),
    "schemas": doc["components"]["schemas"],
    "messages": {key: value["payload"] for key, value in doc["components"]["messages"].items()},
    "access": {key: value.get("x-acesso") for key, value in doc["operations"].items()},
}
(root / "src/main/resources/contrato-2.11.0.json").write_bytes(
    (json.dumps(artifact, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
