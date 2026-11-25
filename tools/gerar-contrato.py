#!/usr/bin/env python3
"""Regenera o recurso Java a partir do YAML fixado. Requer PyYAML apenas para regenerar."""
import hashlib
import json
from pathlib import Path
import yaml

root = Path(__file__).resolve().parents[1]
raw = (root / "docs/asyncapi.yaml").read_bytes()
assert hashlib.sha256(raw).hexdigest() == "47b39a9300cc9b4b0b16f2b6560635fe03f5e81fc45c9efd49647022fc2b0b20"
doc = yaml.safe_load(raw)
artifact = {
    "version": doc["info"]["version"],
    "sha256": hashlib.sha256(raw).hexdigest(),
    "schemas": doc["components"]["schemas"],
    "messages": {key: value["payload"] for key, value in doc["components"]["messages"].items()},
    "access": {key: value.get("x-acesso") for key, value in doc["operations"].items()},
}
(root / "src/main/resources/contrato-2.9.2.json").write_text(
    json.dumps(artifact, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
