#!/usr/bin/env python3
"""Gestión centralizada de la versión de DOCRecorder (Python 3, sin dependencias).

Subcomandos:
  actual                       Imprime la versión actual desde version.properties.
  subir parche|menor|mayor     Sube la versión en version.properties, README.md y CHANGELOG.md.
  notas <version>              Imprime las notas de la versión desde CHANGELOG.md (o commits).
  codigo <version>             Imprime el versionCode de Android (MAYOR*1e6 + MENOR*1e4 + PARCHE*100).
"""

from __future__ import annotations

import datetime
import pathlib
import re
import subprocess
import sys

RAIZ = pathlib.Path(__file__).resolve().parent.parent
ARCHIVO_VERSION = RAIZ / "version.properties"
ARCHIVO_CHANGELOG = RAIZ / "CHANGELOG.md"
ARCHIVO_README = RAIZ / "README.md"

RE_SEMVER = re.compile(r"^v?(\d+)\.(\d+)\.(\d+)$")


def parsear_semver(texto: str) -> tuple[int, int, int]:
    m = RE_SEMVER.match(texto.strip())
    if not m:
        raise SystemExit(f"Error: versión SemVer inválida: «{texto}»")
    return int(m.group(1)), int(m.group(2)), int(m.group(3))


def leer_version_actual() -> str:
    if not ARCHIVO_VERSION.exists():
        raise SystemExit(f"Error: no existe {ARCHIVO_VERSION}")
    for linea in ARCHIVO_VERSION.read_text(encoding="utf-8").splitlines():
        linea = linea.strip()
        if linea.startswith("VERSION="):
            valor = linea.split("=", 1)[1].strip()
            parsear_semver(valor)
            return valor
    raise SystemExit("Error: no se encontró la clave VERSION= en version.properties")


def escribir_version(nueva: str) -> None:
    ARCHIVO_VERSION.write_text(f"VERSION={nueva}\n", encoding="utf-8")


def actualizar_readme(nueva: str) -> None:
    if not ARCHIVO_README.exists():
        return
    contenido = ARCHIVO_README.read_text(encoding="utf-8")
    actualizado, cambios = re.subn(
        r"(\*\*Versión actual:\*\*\s*`)[^`]+(`)",
        rf"\g<1>{nueva}\g<2>",
        contenido,
    )
    if cambios > 0:
        ARCHIVO_README.write_text(actualizado, encoding="utf-8")


def actualizar_changelog(nueva: str) -> None:
    hoy = datetime.date.today().isoformat()
    if not ARCHIVO_CHANGELOG.exists():
        ARCHIVO_CHANGELOG.write_text(
            "# Registro de cambios\n\n"
            "## [Sin publicar]\n\n"
            f"## [{nueva}] - {hoy}\n\n"
            "### Mejoras\n"
            "- Publicación de mantenimiento.\n",
            encoding="utf-8",
        )
        return

    contenido = ARCHIVO_CHANGELOG.read_text(encoding="utf-8")
    patron = re.compile(r"^## \[Sin publicar\]\s*$", re.MULTILINE)
    coincidencia = patron.search(contenido)
    if not coincidencia:
        raise SystemExit("Error: no se encontró el encabezado «## [Sin publicar]» en CHANGELOG.md")

    inicio_bloque = coincidencia.end()
    siguiente_h2 = re.search(r"^## \[", contenido[inicio_bloque:], re.MULTILINE)
    if siguiente_h2:
        fin_bloque = inicio_bloque + siguiente_h2.start()
        resto = contenido[fin_bloque:]
    else:
        fin_bloque = len(contenido)
        resto = ""

    cuerpo_sin_publicar = contenido[inicio_bloque:fin_bloque].strip()
    cabecera = contenido[: coincidencia.start()]

    nuevo_bloque = "## [Sin publicar]\n\n"
    if cuerpo_sin_publicar:
        nuevo_bloque += f"## [{nueva}] - {hoy}\n\n{cuerpo_sin_publicar}\n\n"
    else:
        nuevo_bloque += f"## [{nueva}] - {hoy}\n\n"

    ARCHIVO_CHANGELOG.write_text(cabecera + nuevo_bloque + resto.lstrip("\n"), encoding="utf-8")


def extraer_notas(version: str) -> str:
    mayor, menor, parche = parsear_semver(version)
    v_limpia = f"{mayor}.{menor}.{parche}"

    if ARCHIVO_CHANGELOG.exists():
        contenido = ARCHIVO_CHANGELOG.read_text(encoding="utf-8")
        patron = re.compile(
            rf"^## \[{re.escape(v_limpia)}\][^\n]*\n(.*?)(?=^## \[|\Z)",
            re.MULTILINE | re.DOTALL,
        )
        m = patron.search(contenido)
        if m:
            texto = m.group(1).strip()
            if texto:
                return texto

    # Respaldo: commits desde la etiqueta anterior si CHANGELOG está vacío
    try:
        etiquetas = subprocess.check_output(
            ["git", "tag", "--sort=-v:refname", "--list", "v*"],
            cwd=RAIZ,
            text=True,
            stderr=subprocess.DEVNULL,
        ).splitlines()
        anterior = next((t for t in etiquetas if t != f"v{v_limpia}"), None)
        rango = f"{anterior}..HEAD" if anterior else "HEAD"
        commits = subprocess.check_output(
            ["git", "log", rango, "--no-merges", "--pretty=format:- %s"],
            cwd=RAIZ,
            text=True,
            stderr=subprocess.DEVNULL,
        ).strip()
        if commits:
            return "### Cambios incluidos\n" + commits
    except Exception:
        pass

    return f"Versión {v_limpia} de DOCRecorder."


def calcular_version_code(version: str) -> int:
    mayor, menor, parche = parsear_semver(version)
    return mayor * 1_000_000 + menor * 10_000 + parche * 100


def cmd_subir(tipo: str) -> None:
    mayor, menor, parche = parsear_semver(leer_version_actual())
    if tipo == "parche":
        parche += 1
    elif tipo == "menor":
        menor += 1
        parche = 0
    elif tipo == "mayor":
        mayor += 1
        menor = 0
        parche = 0
    else:
        raise SystemExit("Uso: scripts/version.py subir <parche|menor|mayor>")

    nueva = f"{mayor}.{menor}.{parche}"
    escribir_version(nueva)
    actualizar_readme(nueva)
    actualizar_changelog(nueva)
    print(f"version={nueva}")
    print(f"tag=v{nueva}")


def main(argv: list[str]) -> int:
    if len(argv) < 2:
        raise SystemExit(
            "Uso: scripts/version.py <actual | subir parche|menor|mayor | notas X | codigo X>"
        )

    cmd = argv[1]
    if cmd == "actual":
        print(leer_version_actual())
    elif cmd == "subir":
        if len(argv) != 3:
            raise SystemExit("Uso: scripts/version.py subir <parche|menor|mayor>")
        cmd_subir(argv[2])
    elif cmd == "notas":
        if len(argv) != 3:
            raise SystemExit("Uso: scripts/version.py notas <version>")
        print(extraer_notas(argv[2]))
    elif cmd == "codigo":
        if len(argv) != 3:
            raise SystemExit("Uso: scripts/version.py codigo <version>")
        print(calcular_version_code(argv[2]))
    else:
        raise SystemExit(f"Subcomando desconocido: {cmd}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
