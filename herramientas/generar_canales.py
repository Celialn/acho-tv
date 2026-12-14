"""Genera simulador/canales.json a partir de la lista publica de iptv-org.

Uso:  python herramientas/generar_canales.py [lista.m3u]
(sin argumento descarga la lista de internet)
Edita ORDEN para cambiar que canales salen y en que numero.
Solo se usan emisiones gratuitas y publicas (lista de iptv-org).
"""
import json, re, sys, urllib.request, pathlib

FUENTE = "https://iptv-org.github.io/iptv/countries/es.m3u"

# (nombre que vera la abuela, texto con el que empieza el canal en la lista)
ORDEN = [
    ("La 1", "La 1 ("),
    ("La 2", "La 2 ("),
    ("Antena 3 Int.", "Antena 3 Internacional"),
    ("Clan", "Clan"),
    ("Teledeporte", "Teledeporte"),
    ("Telemadrid", "Telemadrid HD"),
    ("Canal Sur", "Canal Sur Andalucia"),
    ("TV3", "TV3 (Spain)"),
    ("Trece", "Trece"),
    ("DMAX", "DMAX"),
    ("Boing", "Boing"),
    ("Real Madrid TV", "Real Madrid TV ("),
]

PRUEBA = {"nombre": "Canal de prueba", "url": "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", "logo": ""}


def leer_m3u(texto):
    canales, info = [], None
    for linea in texto.splitlines():
        linea = linea.strip()
        if linea.startswith("#EXTINF"):
            logo = re.search(r'tvg-logo="([^"]*)"', linea)
            ua = re.search(r'http-user-agent="([^"]*)"', linea)
            titulo = linea.rsplit('",', 1)[1] if '",' in linea else linea.split(",", 1)[1]
            info = {"titulo": titulo, "logo": logo.group(1) if logo else "",
                    "user_agent": ua.group(1) if ua else ""}
        elif linea and not linea.startswith("#") and info:
            info["url"] = linea
            canales.append(info)
            info = None
    return canales


def main():
    if len(sys.argv) > 1:
        texto = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
    else:
        req = urllib.request.Request(FUENTE, headers={"User-Agent": "Mozilla/5.0"})
        texto = urllib.request.urlopen(req, timeout=30).read().decode("utf-8")
    todos = leer_m3u(texto)
    salida = []
    for nombre, prefijo in ORDEN:
        c = next((c for c in todos if c["titulo"].startswith(prefijo)), None)
        if c:
            canal = {"nombre": nombre, "url": c["url"], "logo": c["logo"]}
            if c["user_agent"]:
                canal["user_agent"] = c["user_agent"]
            salida.append(canal)
        else:
            print("No encontrado:", nombre)
    salida.append(PRUEBA)
    destino = pathlib.Path(__file__).resolve().parent.parent / "simulador" / "canales.json"
    destino.write_text(json.dumps(salida, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"{len(salida)} canales guardados en {destino}")


if __name__ == "__main__":
    main()
