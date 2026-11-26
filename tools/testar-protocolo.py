#!/usr/bin/env python3
"""Executa o testador oficial do commit fixado contra um servidor Java no banco de testes."""
import hashlib
import io
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import sys
import time
import urllib.request
import uuid
import zipfile

root = Path(__file__).resolve().parents[1]
commit = "e68752a97a1cf90060f3c13e275e8123f5f9a66b"
config = (root / (sys.argv[1] if len(sys.argv) > 1 else "config/mysql-test.properties")).resolve()
keys = dict(line.split("=", 1) for line in config.read_text(encoding="utf-8").splitlines()
            if line and not line.lstrip().startswith(("#", "!")) and "=" in line)
if keys.get("database", "").strip() != "ep1_reserva_salas_teste":
    raise SystemExit("Use somente o banco ep1_reserva_salas_teste; dados da aplicacao protegidos.")
if not shutil.which("node"):
    raise SystemExit("Instale Node.js 18+ para executar o testador oficial.")
destino = root / "build/protocolo-oficial" / commit
spec = root / "docs/asyncapi.yaml"
if not (destino / "scripts/testar-servidor.mjs").exists() or not (destino / "asyncapi.yaml").exists():
    url = f"https://codeload.github.com/pedrosalvatori/protocolo-reserva-salas/zip/{commit}"
    with urllib.request.urlopen(url, timeout=30) as resposta:
        arquivo = zipfile.ZipFile(io.BytesIO(resposta.read()))
    for nome in arquivo.namelist():
        partes = nome.split("/")[1:]
        if not partes or not partes[-1] or partes[0] not in ("scripts", "assets", "asyncapi.yaml", "package.json"):
            continue
        if ".." in partes:
            raise SystemExit("Caminho invalido no arquivo oficial")
        alvo = destino.joinpath(*partes)
        alvo.parent.mkdir(parents=True, exist_ok=True)
        alvo.write_bytes(arquivo.read(nome))
assert (destino / "asyncapi.yaml").read_bytes() == spec.read_bytes()
assert hashlib.sha256(spec.read_bytes()).hexdigest() == "5de82920dbc37da614698997ebfcf680de92212cb3987e0062b330826ee0960e"
with socket.socket() as sock:
    sock.bind(("127.0.0.1", 0))
    porta = sock.getsockname()[1]


def sala_de_destino(sala=None):
    """Prepara ou remove a segunda sala exigida pelo caso de troca do testador."""
    with socket.create_connection(("127.0.0.1", porta), timeout=10) as sock, sock.makefile("rwb") as canal:
        def pedir(op, **campos):
            canal.write((json.dumps({"op": op, **campos}) + "\n").encode("utf-8"))
            canal.flush()
            return json.loads(canal.readline())

        login = pedir("login", email="admin@admin.com", password="admin")
        if login["status"] != "200":
            raise RuntimeError(f"Login do admin de testes: {login['status']} {login['message']}")
        token = login["token"]
        try:
            if sala is None:
                resposta = pedir("create_room", token=token, name=f"Destino teste {uuid.uuid4().hex[:10]}",
                                  capacity="20", location="Bloco T", resources=[],
                                  slots=[f"{dia}T{aula}" for dia in range(2, 8) for aula in (1, 2, 3)])
                if resposta["status"] != "201":
                    raise RuntimeError(f"Sala de destino: {resposta['status']} {resposta['message']}")
                return resposta["room_id"]
            resposta = pedir("delete_room", token=token, room_id=sala)
            if resposta["status"] != "200":
                raise RuntimeError(f"Limpeza da sala de destino: {resposta['status']} {resposta['message']}")
        finally:
            pedir("logout", token=token)


log_path = root / "build/servidor-oficial.log"
with log_path.open("w", encoding="utf-8") as log:
    servidor = subprocess.Popen(["java", "-cp", "build/classes" + os.pathsep + "lib/*",
        "br.edu.utfpr.sd.ep1.Servidor", str(porta), str(config)], cwd=root, stdout=log, stderr=subprocess.STDOUT)
    try:
        for tentativa in range(100):
            try:
                with socket.create_connection(("127.0.0.1", porta), timeout=.3):
                    break
            except OSError:
                if servidor.poll() is not None:
                    raise SystemExit(log_path.read_text(encoding="utf-8"))
                time.sleep(.1)
        else:
            raise SystemExit("Servidor nao iniciou em 10 segundos")
        sala = sala_de_destino()
        try:
            resultado = subprocess.run(["node", str(destino / "scripts/testar-servidor.mjs"),
                "127.0.0.1", str(porta), "--timeout", "10000"], cwd=root)
        finally:
            try:
                sala_de_destino(sala)
            except (OSError, RuntimeError) as erro:
                print(str(erro), file=sys.stderr)
    finally:
        servidor.terminate()
        try:
            servidor.wait(timeout=5)
        except subprocess.TimeoutExpired:
            servidor.kill()
            servidor.wait()
raise SystemExit(resultado.returncode)
