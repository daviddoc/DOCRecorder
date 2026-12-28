#!/usr/bin/env python3
"""Publicación segura de binarios y manifiestos de DOCRecorder en GitHub Releases (Python 3).

Subcomandos:
  subir <archivo> <plataforma> <arq> <tag>   Sube binario renombrado + manifiesto JSON a una release en borrador.
  paquete <archivo> <nombre> <tag>           Sube un paquete de primera instalación (sin manifiesto) a borrador.
  comprobar <tag>                            Comprueba que todos los binarios y manifiestos están en la release.
  transicion <tag>                           Actualiza la antigua rolling release «latest» (situación A).
"""

from __future__ import annotations

import datetime
import hashlib
import json
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

import version as version_mod

APP_NAME = "DOCRecorder"
DEFAULT_REPO = "daviddoc/DOCRecorder"
CANAL = "estable"

# Plataformas obligatorias para comprobar antes de publicar (plataforma, arquitectura, extensión)
PLATAFORMAS_ESPERADAS: list[tuple[str, str, str]] = [
    ("android", "arm64", "apk"),
]
PAQUETES_ESPERADOS: list[str] = []

# Etiqueta antigua de la rolling release (situación A)
TAG_ROLLING_ANTIGUO = "latest"
APK_ROLLING_ANTIGUO = "DOCRecorder-release.apk"
VERSION_CODE_TRANSICION = 1_000_000


def obtener_repo() -> str:
    return os.environ.get("GITHUB_REPOSITORY", DEFAULT_REPO).strip() or DEFAULT_REPO


def ejecutar_gh(args: list[str], capturar: bool = True) -> subprocess.CompletedProcess[str]:
    cmd = ["gh", *args]
    res = subprocess.run(
        cmd,
        text=True,
        capture_output=capturar,
        check=False,
    )
    if res.returncode != 0:
        detalle = (res.stderr or res.stdout or "").strip()
        raise SystemExit(f"Error ejecutando {' '.join(cmd)}: {detalle}")
    return res


def consultar_release(tag: str) -> dict:
    res = ejecutar_gh(["release", "view", tag, "--json", "tagName,isDraft,isPrerelease,assets"])
    try:
        return json.loads(res.stdout)
    except json.JSONDecodeError as exc:
        raise SystemExit(f"Error interpretando respuesta de gh release view {tag}: {exc}")


def verificar_tag_y_borrador(tag: str) -> tuple[str, dict]:
    v_actual = version_mod.leer_version_actual()
    tag_esperado = f"v{v_actual}"
    if tag != tag_esperado:
        raise SystemExit(
            f"Error: la etiqueta «{tag}» no coincide con version.properties («{tag_esperado}»)."
        )
    datos = consultar_release(tag)
    if not datos.get("isDraft", False):
        raise SystemExit(
            f"Error: la release «{tag}» ya está publicada. Una versión publicada no se modifica nunca; publica otra versión."
        )
    return v_actual, datos


def calcular_sha256(ruta: pathlib.Path) -> str:
    h = hashlib.sha256()
    with ruta.open("rb") as f:
        while True:
            bloque = f.read(1024 * 1024)
            if not bloque:
                break
            h.update(bloque)
    return h.hexdigest()


def obtener_commit_corto() -> str:
    env_commit = os.environ.get("DOC_COMMIT", "").strip()
    if env_commit:
        return env_commit[:12]
    try:
        return (
            subprocess.check_output(
                ["git", "rev-parse", "--short=7", "HEAD"],
                cwd=version_mod.RAIZ,
                text=True,
                stderr=subprocess.DEVNULL,
            )
            .strip()
        )
    except Exception:
        return "local"


def extension_para_plataforma(plataforma: str, archivo: pathlib.Path) -> str:
    if plataforma == "android":
        return "apk"
    if plataforma == "windows":
        return "exe"
    ext = archivo.suffix.lstrip(".")
    return ext


def nombre_binario_release(v: str, plataforma: str, arq: str, ext: str) -> str:
    sufijo = f".{ext}" if ext else ""
    return f"{APP_NAME}-{v}-{plataforma}-{arq}{sufijo}"


def nombre_manifiesto(plataforma: str, arq: str) -> str:
    return f"{APP_NAME}-{plataforma}-{arq}.json"


def cmd_subir(ruta_str: str, plataforma: str, arq: str, tag: str) -> None:
    origen = pathlib.Path(ruta_str)
    if not origen.is_file():
        raise SystemExit(f"Error: no existe el archivo «{origen}».")

    v_actual, _ = verificar_tag_y_borrador(tag)
    ext = extension_para_plataforma(plataforma, origen)
    nombre_bin = nombre_binario_release(v_actual, plataforma, arq, ext)
    nombre_json = nombre_manifiesto(plataforma, arq)

    compilacion = int(os.environ.get("GITHUB_RUN_NUMBER", "0") or "0")
    commit = obtener_commit_corto()
    fecha = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    tamano = origen.stat().st_size
    sha256 = calcular_sha256(origen)

    manifiesto: dict[str, object] = {
        "version": v_actual,
        "compilacion": compilacion,
        "commit": commit,
        "fecha": fecha,
        "plataforma": plataforma,
        "arquitectura": arq,
        "canal": CANAL,
        "archivo": nombre_bin,
        "tamano": tamano,
        "sha256": sha256,
        "tag": tag,
    }
    if plataforma == "android":
        manifiesto["version_code"] = version_mod.calcular_version_code(v_actual)

    with tempfile.TemporaryDirectory(prefix="doc_subir_") as tmp:
        tmp_dir = pathlib.Path(tmp)
        destino_bin = tmp_dir / nombre_bin
        destino_json = tmp_dir / nombre_json
        shutil.copy2(origen, destino_bin)
        destino_json.write_text(
            json.dumps(manifiesto, indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )
        ejecutar_gh(
            ["release", "upload", tag, str(destino_bin), str(destino_json), "--clobber"],
            capturar=False,
        )
        print(f"Subidos a borrador {tag}: {nombre_bin} ({tamano} bytes) y {nombre_json}")


def cmd_paquete(ruta_str: str, nombre_destino: str, tag: str) -> None:
    origen = pathlib.Path(ruta_str)
    if not origen.is_file():
        raise SystemExit(f"Error: no existe el paquete «{origen}».")
    if not nombre_destino or "/" in nombre_destino or "\\" in nombre_destino:
        raise SystemExit(f"Error: nombre de paquete inválido: «{nombre_destino}».")

    verificar_tag_y_borrador(tag)

    with tempfile.TemporaryDirectory(prefix="doc_paquete_") as tmp:
        destino = pathlib.Path(tmp) / nombre_destino
        shutil.copy2(origen, destino)
        ejecutar_gh(["release", "upload", tag, str(destino), "--clobber"], capturar=False)
        print(f"Subido paquete de primera instalación a borrador {tag}: {nombre_destino}")


def cmd_comprobar(tag: str) -> None:
    v_actual, datos = verificar_tag_y_borrador(tag)
    nombres_presentes = {a.get("name", "") for a in datos.get("assets", [])}

    faltantes: list[str] = []
    for plat, arq, ext in PLATAFORMAS_ESPERADAS:
        b = nombre_binario_release(v_actual, plat, arq, ext)
        m = nombre_manifiesto(plat, arq)
        if b not in nombres_presentes:
            faltantes.append(b)
        if m not in nombres_presentes:
            faltantes.append(m)

    for paq in PAQUETES_ESPERADOS:
        nombre_paq = paq.replace("{version}", v_actual)
        if nombre_paq not in nombres_presentes:
            faltantes.append(nombre_paq)

    if faltantes:
        raise SystemExit(
            f"Error: faltan archivos en la release borrador «{tag}»: " + ", ".join(faltantes)
        )
    print(f"Comprobación correcta para {tag}: todos los binarios y manifiestos están presentes.")


def cmd_transicion(tag: str) -> None:
    v_actual = version_mod.leer_version_actual()
    tag_esperado = f"v{v_actual}"
    if tag != tag_esperado:
        raise SystemExit(
            f"Error: la etiqueta «{tag}» no coincide con version.properties («{tag_esperado}»)."
        )

    # Comprobar si existe la antigua rolling release «latest»
    probe = subprocess.run(
        ["gh", "release", "view", TAG_ROLLING_ANTIGUO, "--json", "tagName,isDraft,isPrerelease"],
        text=True,
        capture_output=True,
        check=False,
    )
    if probe.returncode != 0:
        print(f"No existe la release antigua «{TAG_ROLLING_ANTIGUO}»; transición omitida.")
        return

    # Marcar la antigua rolling release como prerelease y no latest
    ejecutar_gh(
        ["release", "edit", TAG_ROLLING_ANTIGUO, "--prerelease", "--latest=false"],
        capturar=False,
    )

    nombre_apk_nuevo = nombre_binario_release(v_actual, "android", "arm64", "apk")
    repo = obtener_repo()
    fecha = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    notas = version_mod.extraer_notas(v_actual)

    with tempfile.TemporaryDirectory(prefix="doc_transicion_") as tmp:
        tmp_dir = pathlib.Path(tmp)
        ejecutar_gh(
            [
                "release",
                "download",
                tag,
                "--pattern",
                nombre_apk_nuevo,
                "--dir",
                str(tmp_dir),
            ],
            capturar=False,
        )
        apk_descargado = tmp_dir / nombre_apk_nuevo
        if not apk_descargado.is_file():
            raise SystemExit(
                f"Error: no se pudo descargar «{nombre_apk_nuevo}» desde la release «{tag}»."
            )

        apk_antiguo = tmp_dir / APK_ROLLING_ANTIGUO
        shutil.copy2(apk_descargado, apk_antiguo)

        manifiesto_antiguo = {
            "versionCode": VERSION_CODE_TRANSICION,
            "versionName": v_actual,
            "publishedAt": fecha,
            "apkUrl": f"https://github.com/{repo}/releases/download/{TAG_ROLLING_ANTIGUO}/{APK_ROLLING_ANTIGUO}",
            "changelog": (
                f"Migración al nuevo sistema de versiones numeradas (DOCRecorder {v_actual}).\n\n"
                f"{notas}"
            ),
        }
        ruta_version_json = tmp_dir / "version.json"
        ruta_version_json.write_text(
            json.dumps(manifiesto_antiguo, indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )

        ejecutar_gh(
            [
                "release",
                "upload",
                TAG_ROLLING_ANTIGUO,
                str(apk_antiguo),
                str(ruta_version_json),
                "--clobber",
            ],
            capturar=False,
        )
        print(
            f"Transición aplicada en «{TAG_ROLLING_ANTIGUO}» -> {APK_ROLLING_ANTIGUO} "
            f"(versionCode {VERSION_CODE_TRANSICION}, apunta a {tag})."
        )


def main(argv: list[str]) -> int:
    if len(argv) < 2:
        raise SystemExit(
            "Uso: scripts/publicar.py <subir | paquete | comprobar | transicion> ..."
        )
    cmd = argv[1]
    if cmd == "subir":
        if len(argv) != 6:
            raise SystemExit("Uso: scripts/publicar.py subir <archivo> <plataforma> <arq> <tag>")
        cmd_subir(argv[2], argv[3], argv[4], argv[5])
    elif cmd == "paquete":
        if len(argv) != 5:
            raise SystemExit("Uso: scripts/publicar.py paquete <archivo> <nombre> <tag>")
        cmd_paquete(argv[2], argv[3], argv[4])
    elif cmd == "comprobar":
        if len(argv) != 3:
            raise SystemExit("Uso: scripts/publicar.py comprobar <tag>")
        cmd_comprobar(argv[2])
    elif cmd == "transicion":
        if len(argv) != 3:
            raise SystemExit("Uso: scripts/publicar.py transicion <tag>")
        cmd_transicion(argv[2])
    else:
        raise SystemExit(f"Subcomando desconocido: {cmd}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
