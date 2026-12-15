"""Genera canales/canales.json (lo usan la app Android y el simulador) a partir de la lista publica de iptv-org.

Uso:  python herramientas/generar_canales.py [lista.m3u]
(sin argumento descarga la lista de internet)
Edita ORDEN para cambiar que canales salen y en que numero.
Solo se usan emisiones gratuitas y publicas (lista de iptv-org).
"""
import json, re, sys, urllib.request, pathlib

FUENTE = "https://iptv-org.github.io/iptv/countries/es.m3u"

# Orden de los canales, como en la tele de siempre.
# ("Nombre", "m3u:<inicio del nombre en la lista>")  -> emision gratuita directa
# ("Nombre", "app:<nombre de la app oficial>")       -> se abre la app oficial (hay que iniciar sesion una vez)
ORDEN = [
    ("La 1", "m3u:La 1 ("),
    ("La 2", "m3u:La 2 ("),
    ("Antena 3", "app:Atresplayer"),
    ("Cuatro", "app:Mitele"),
    ("Telecinco", "app:Mitele"),
    ("laSexta", "app:Atresplayer"),
    ("Nova", "app:Atresplayer"),
    ("Neox", "app:Atresplayer"),
    ("FDF", "app:Mitele"),
    ("Divinity", "app:Mitele"),
    ("Energy", "app:Mitele"),
    ("Mega", "app:Atresplayer"),
    ("Atreseries", "app:Atresplayer"),
    ("Be Mad", "app:Mitele"),
    ("Clan", "m3u:Clan"),
    ("Boing", "app:Mitele"),
    ("Teledeporte", "m3u:Teledeporte"),
    ("24 Horas", "m3u:24 Horas (Spain)"),
    ("Trece", "m3u:Trece"),
    ("DMAX", "m3u:DMAX"),
    ("Squirrel", "m3u:Squirrel ("),
    ("Real Madrid TV", "m3u:Real Madrid TV ("),
    ("Telemadrid", "m3u:Telemadrid HD"),
    ("Canal Sur", "m3u:Canal Sur Andalucia"),
    ("TV3", "m3u:TV3 (Spain)"),
    ("Antena 3 Int.", "m3u:Antena 3 Internacional"),
]

# Enlace al directo dentro de la app oficial: asi se abre la emision, no la portada de la app.
DIRECTOS = {
    "Antena 3": "https://www.atresplayer.com/directos/antena3/",
    "laSexta": "https://www.atresplayer.com/directos/lasexta/",
    "Neox": "https://www.atresplayer.com/directos/neox/",
    "Nova": "https://www.atresplayer.com/directos/nova/",
    "Mega": "https://www.atresplayer.com/directos/mega/",
    "Atreseries": "https://www.atresplayer.com/directos/atreseries/",
    "Telecinco": "https://www.mediasetinfinity.es/directo/telecinco/",
    "Cuatro": "https://www.mediasetinfinity.es/directo/cuatro/",
    "FDF": "https://www.mediasetinfinity.es/directo/fdf/",
    "Divinity": "https://www.mediasetinfinity.es/directo/divinity/",
    "Energy": "https://www.mediasetinfinity.es/directo/energy/",
    "Be Mad": "https://www.mediasetinfinity.es/directo/bemad/",
    "Boing": "https://www.mediasetinfinity.es/directo/boing/",
}

def slug(nombre):
    return re.sub(r"[^a-z0-9]", "", nombre.lower().replace("ñ", "n"))


def poner_icono(canal, carpeta):
    """Logo que va dentro de la app (canales/logos/<slug>.png), si existe."""
    ruta = f"logos/{slug(canal['nombre'])}.png"
    if (carpeta / ruta).exists():
        canal["icono"] = ruta
    return canal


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
    for nombre, origen in ORDEN:
        tipo, prefijo = origen.split(":", 1)
        if tipo == "app":
            canal = {"nombre": nombre, "app": prefijo}
            if nombre in DIRECTOS:
                canal["directo"] = DIRECTOS[nombre]
            salida.append(canal)
            continue
        c = next((c for c in todos if c["titulo"].startswith(prefijo)), None)
        if c:
            canal = {"nombre": nombre, "url": c["url"], "logo": c["logo"]}
            if c["user_agent"]:
                canal["user_agent"] = c["user_agent"]
            salida.append(canal)
        else:
            print("No encontrado:", nombre)
    carpeta = pathlib.Path(__file__).resolve().parent.parent / "canales"
    salida = [poner_icono(c, carpeta) for c in salida]
    destino = carpeta / "canales.json"
    destino.write_text(json.dumps(salida, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"{len(salida)} canales guardados en {destino}")


if __name__ == "__main__":
    main()
