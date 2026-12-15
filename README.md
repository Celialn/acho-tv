# TV Abuela

App muy sencilla para ver la tele en un **Fire TV Stick** (Amazon) o un **Xiaomi TV Stick** (Android TV).
Se maneja igual que una tele de toda la vida:

| Botón del mando | Qué hace |
|---|---|
| **▲ / ▼** (o CH+ / CH−) | Cambiar de canal |
| **OK** | Abrir la lista de canales · en Antena 3, Nova, etc. abre su app oficial |
| **Atrás** | Cerrar la lista (nunca saca de la app por accidente) |
| **Menú (☰)** | Abrir la lista, también mientras se ve Atresplayer o Mediaset |
| **Números** (si el mando los tiene) | Ir directo a un canal |

- Arranca sola en el último canal visto.
- Número y nombre del canal en letras grandes al cambiar.
- Si un canal no funciona, lo dice claro y se pasa al siguiente con ▲▼.

## Canales

| Nº | Canal | Cómo se ve |
|---|---|---|
| 1, 2 | La 1, La 2 | Directo, gratis |
| 3, 6, 7, 8, 12, 13 | Antena 3, laSexta, Nova, Neox, Mega, Atreseries | Se abre la app **Atresplayer** |
| 4, 5, 9, 10, 11, 14, 16 | Cuatro, Telecinco, FDF, Divinity, Energy, Be Mad, Boing | Se abre la app **Mediaset Infinity** (antes Mitele) |
| 15, 17–26 | Clan, Teledeporte, 24 Horas, Trece, DMAX, Squirrel, Real Madrid TV, Telemadrid, Canal Sur, TV3, Antena 3 Int. | Directo, gratis |

Los canales de Atresmedia y Mediaset van cifrados y solo se pueden ver en sus apps oficiales.
Hay que **instalar Atresplayer y Mitele en el stick e iniciar sesión una vez** (la cuenta gratuita
permite ver los directos). Al pulsar OK en esos canales, TV Abuela abre la app; con *Atrás* se vuelve.

Los canales directos salen de la lista pública de emisiones gratuitas de
[iptv-org](https://github.com/iptv-org/iptv). Algunos (La 1, Teledeporte, TV3) solo funcionan desde España.

## Estructura

| Carpeta | Qué hay |
|---|---|
| `canales/canales.json` | Lista de canales (la usan la app y el simulador) |
| `android/` | App Android TV / Fire TV (Kotlin + Media3/ExoPlayer) |
| `simulador/` | Versión web para probar en el PC |
| `herramientas/generar_canales.py` | Regenera `canales.json` |

## Compilar la APK

Necesita Java 17+ y el SDK de Android (viene con Android Studio). En `android/local.properties`:
`sdk.dir=C\:/Users/<tu usuario>/AppData/Local/Android/Sdk`

```powershell
cd android; .\gradlew assembleDebug
```

La APK queda en `android/app/build/outputs/apk/debug/app-debug.apk`.

### Probarla en un emulador de Android TV

En Android Studio: *Device Manager → + → TV → Television (1080p)* con una imagen **Android TV**. Con el emulador abierto:

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r android\app\build\outputs\apk\debug\app-debug.apk
```

### Instalarla en el Fire TV Stick

1. En el stick: *Configuración → Mi Fire TV → Opciones para desarrolladores → Depuración ADB: Sí*.
2. Mira la IP en *Configuración → Mi Fire TV → Acerca de → Red*.
3. Desde el PC (misma wifi):

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" connect <IP-del-stick>
```

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r android\app\build\outputs\apk\debug\app-debug.apk
```

4. Permisos (una sola vez): abrirse al encender, y el servicio que lee el mando, tapa la carga de las otras apps
   y gestiona el botón Casa (una pulsación vuelve a TV Abuela; dos seguidas dejan salir al menú):

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb shell appops set es.tvabuela SYSTEM_ALERT_WINDOW allow
& $adb shell appops set com.antena3.atresplayer.tv PICTURE_IN_PICTURE ignore
& $adb shell settings put secure enabled_accessibility_services es.tvabuela/es.tvabuela.Zapping
& $adb shell settings put secure accessibility_enabled 1
```

No fuerces el cierre de TV Abuela: desactiva ese servicio.

Para ir a un canal desde el PC: `adb shell am start -n es.tvabuela/.MainActivity --ei canal 7`

En el Xiaomi TV Stick es igual (*Ajustes → Preferencias del dispositivo → Información → pulsar 7 veces en Compilación*
para activar las opciones de desarrollador y la depuración USB/red).

## Probar el simulador web

```powershell
python -m http.server 8765
```

Abre http://localhost:8765. Flechas = mando, Intro = OK, Esc = Atrás, L = lista, números.
En el navegador algunos canales no cargan (restricciones de las webs); en la APK sí.

## Cambiar los canales

Edita `ORDEN` en `herramientas/generar_canales.py` y ejecuta:

```powershell
python herramientas/generar_canales.py
```

Después recompila la APK.
