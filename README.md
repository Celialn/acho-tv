<img src="docs/icono.png" width="140" align="right" alt="Un limón con gafas de sol dentro de una tele">

# 🍋 Acho TV

**Convierte una tele antigua, sin smart TV, sin antena y sin TDT, en una tele normal. Solo hace falta un Fire TV
Stick y wifi.**

Hecho en Murcia, con cariño y con un número poco razonable de pruebas viendo Nova.

![Lista de canales de Acho TV](docs/lista.png)

## Por qué existe esto

En la habitación hay una tele antigua. No es smart TV, no se conecta a internet, no le llega la antena y no tiene TDT.
Como tele, es un marco de fotos negro muy grande.

Pero la pantalla funciona perfectamente, y tirar una tele que funciona es pecado. Así que, en vez de comprar otra o
llenar la casa de cables, le enchufamos un Fire TV Stick: los canales llegan por la wifi y la tele vieja no se entera
de que la han modernizado.

Quedaba un problema. Mi abuela quiere ver Nova y Antena 3. Ya está. Ese es el documento de requisitos completo.
El Fire TV, en cambio, le propone un menú con 400 carteles, tres perfiles, una app distinta
para cada cadena y un botón que te saca de todo sin querer. Para ver la novela hay que saber en qué *app*
vive el canal, y eso no es ver la tele: es hacer oposiciones.

Así que esta app hace lo que hacía la tele de siempre:

- 🔌 La enciendes y **sale el último canal que estabas viendo**.
- 🔼 Flecha arriba, siguiente canal. 🔽 Flecha abajo, el anterior.
- 🏠 Si pulsa Casa sin querer, **vuelve sola** a la tele. Para salir de verdad hay que pulsarla dos veces.
- 🔢 Número y nombre del canal en letras de las que se leen sin buscar las gafas.
- 🌤️ La hora y el tiempo que hace en Murcia. Spoiler: sol.

## El mando

| Botón | Qué hace |
|---|---|
| **▲ / ▼** (o CH+ / CH−) | Cambiar de canal |
| **☰** | Abrir la lista de canales |
| **OK** | Abrir la lista. En un canal de Atresplayer o Mediaset parado, vuelve a ponerlo |
| **Atrás** | Cerrar la lista. No saca de la app, por mucho que se insista |
| **Casa** | Una vez: vuelve a la tele. Dos veces seguidas: sale al menú (modo nieta) |
| **Números**, si el mando los tiene | Ir directo a un canal |

## ¿Qué necesito?

- Una tele con **un HDMI libre**. Da igual lo vieja que sea y que no tenga internet, antena ni TDT.
- Un **Fire TV Stick** compatible (mira la tabla de abajo) y un enchufe para él.
- **Wifi** que llegue hasta la tele. Todo va por internet: sin wifi volvemos al marco de fotos.
- Un ordenador con **Windows o Linux**, solo para instalarlo.

¿Tu tele es tan veterana que solo tiene euroconector? Existen adaptadores de HDMI a euroconector, pero no lo he probado.

## ¿Funciona en mi Fire TV?

| Aparato | ¿Funciona? |
|---|---|
| **Fire TV Stick 4K Plus** (Fire OS 8) | ✅ Probado de verdad |
| Otros Fire TV con **Fire OS 8 o 7** | 🟡 Debería, pero no lo he probado |
| Fire TV con **Fire OS 6** | 🟡 Quizá. La pantalla que tapa las cargas se quita a los 8 segundos, a ojo |
| Fire TV con **Fire OS 5** | ❌ Demasiado antiguo (hace falta Android 6 o superior) |
| Fire TV con **Vega OS**, como el **Stick 4K Select** | ❌ No usa Android, así que no admite esta app |
| Xiaomi TV Stick y otros Android TV | 🟡 Debería, pero no lo he probado |

**Míralo antes de comprar o instalar:** *Configuración → Mi Fire TV → Acerca de*. Si pone **Fire OS**, adelante.
Si es **Vega OS**, no pierdas la tarde. Los modelos nuevos se parecen mucho entre sí, y alguno de 2026 ya lleva Vega.

Versiones de Fire OS y su Android: [documentación de Amazon](https://developer.amazon.com/docs/fire-tv/fire-os-overview.html).

## Instalación (la hace la nieta, no la abuela)

El ordenador tiene que estar en la misma wifi que el Fire TV y tener [Android Studio](https://developer.android.com/studio)
instalado y abierto al menos una vez, para que descargue el SDK.

### 1. Prepara el Fire TV

Instala desde su tienda **Atresplayer** y **Mediaset Infinity** (antes Mitele), e inicia sesión una vez en cada una.
Con la cuenta gratuita basta.

Luego, en *Configuración → Mi Fire TV → Acerca de*, pulsa 7 veces sobre el nombre del aparato. Aparecerán las
*Opciones para desarrolladores*: activa ahí **Depuración ADB**. La IP está en *Acerca de → Red*.

### 2. Descarga el proyecto y prepara la terminal

Usa **la misma ventana** para todos los pasos. Si la cierras, repite este.

**Windows** (PowerShell):

```powershell
git clone https://github.com/Celialn/acho-tv.git
cd acho-tv
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:Path += ";$env:ANDROID_HOME\platform-tools"
```

**Linux** (bash):

```bash
git clone https://github.com/Celialn/acho-tv.git
cd acho-tv
export JAVA_HOME="$HOME/android-studio/jbr"   # o la carpeta donde tengas Android Studio
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$PATH:$ANDROID_HOME/platform-tools"
```

### 3. Compila la app

**Windows:**

```powershell
cd android; .\gradlew assembleRelease; cd ..
```

**Linux:**

```bash
cd android && ./gradlew assembleRelease; cd ..
```

### 4. Instálala

A partir de aquí, los comandos son **los mismos en Windows y en Linux**. La primera vez, la tele preguntará si te fías
del ordenador. Di que sí.

```
adb connect IP_DEL_FIRE_TV
adb install -r android/app/build/outputs/apk/release/AchoTV-release.apk
```

### 5. Dale los permisos

Solo una vez. Por orden: abrirse sola al encender, que Atresplayer no se quede en una ventanita al cambiar de canal, y
activar el servicio que entiende el mando dentro de las otras apps (los dos últimos).

```
adb shell appops set es.tvabuela SYSTEM_ALERT_WINDOW allow
adb shell appops set com.antena3.atresplayer.tv PICTURE_IN_PICTURE ignore
adb shell settings put secure enabled_accessibility_services es.tvabuela/es.tvabuela.Zapping
adb shell settings put secure accessibility_enabled 1
```

> ⚠️ El tercer comando sustituye a otros servicios de accesibilidad que tuvieras activos (VoiceView, por ejemplo).

### 6. Ábrela

Y entrega el mando a la autoridad competente.

```
adb shell am start -n es.tvabuela/.MainActivity
```

### Si algo va mal

- **Las flechas no cambian de canal dentro de Nova o Telecinco:** alguien ha forzado el cierre de Acho TV y eso
  desactiva el servicio. Repite los dos últimos comandos del paso 5.
- **Sale una pantalla de iniciar sesión:** entra en esa app con tu cuenta y vuelve.
- **Poner un canal a distancia**, para sorprender: `adb shell am start -n es.tvabuela/.MainActivity --ei canal 7`

## Los canales

| Nº | Canal | Cómo se ve |
|---|---|---|
| 1, 2 | La 1, La 2 | Dentro de la app |
| 3, 6, 7, 8, 12, 13 | Antena 3, laSexta, Nova, Neox, Mega, Atreseries | Con **Atresplayer** |
| 4, 5, 9, 10, 11, 14, 16 | Cuatro, Telecinco, FDF, Divinity, Energy, Be Mad, Boing | Con **Mediaset Infinity** |
| 15, 17–26 | Clan, Teledeporte, 24 Horas, Trece, DMAX, Squirrel, Real Madrid TV, Telemadrid, Canal Sur, TV3, Antena 3 Int. | Dentro de la app |

Los de "dentro de la app" salen de la lista de emisiones públicas de
[iptv-org](https://github.com/iptv-org/iptv). Algunos solo funcionan desde España, y cualquiera puede cambiar de
dirección sin avisar.

Para cambiar los canales o su orden, edita `ORDEN` en `herramientas/generar_canales.py`, ejecuta
`python herramientas/generar_canales.py` (en Linux, `python3`) y vuelve a compilar.

### Cuánto tardan en cambiar

Medido en un Fire TV Stick 4K Plus, con las apps ya abiertas:

| Canales | Tiempo |
|---|---|
| Mediaset | 3-6 s |
| Atresplayer, volviendo al mismo canal | 7-8 s |
| Atresplayer, a otro canal | 10-12 s |
| La primera vez tras un reinicio | 15-17 s |

## Cómo funciona por dentro

Atresmedia y Mediaset solo se pueden ver en sus apps oficiales. Acho TV **no se salta nada**: las abre en el
canal correcto, con sus anuncios y todo, y disimula.

- **La cortina** (`Cortina.kt`): mientras la otra app carga, la tapa con el logo del canal. Cuando empieza a
  sonar, se quita. Es teatro, pero del bueno.
- **El mando** (`Zapping.kt`): un servicio de accesibilidad escucha las flechas dentro de la otra app y las
  convierte en cambios de canal. No envía ni guarda lo que se pulsa.
- **El nombre**: por dentro la app se sigue llamando `es.tvabuela`, que es como nació.
- **La pantalla** (`MainActivity.kt`, `ListaCanales.kt`): canales propios, cartel y lista.
- **El arranque** (`Arranque.kt`): se abre sola al encender.
- **El tiempo** (`Tiempo.kt`): lo pide a [Open-Meteo](https://open-meteo.com) para Murcia. Si tu abuela vive en otro
  sitio, cambia ahí las coordenadas. O múdala a Murcia.

| Carpeta | Qué hay |
|---|---|
| `android/` | La app (Kotlin + Media3) |
| `canales/` | La lista de canales y sus logos |
| `herramientas/` | El generador de la lista |
| `simulador/` | Versión web para probar en el PC: `python -m http.server 8765` y abre http://localhost:8765 |

## Licencia

Código abierto a todos, pero no para venderlo: puedes usarlo, cambiarlo y compartirlo gratis para lo que quieras,
menos para ganar dinero. Es la [PolyForm Noncommercial 1.0.0](LICENSE.md).

Si se lo instalas a tu abuela, ya has pagado.

## Letra pequeña

Proyecto personal, sin ánimo de lucro y sin relación con Atresmedia, Mediaset, RTVE, Amazon ni ninguna otra cadena.
Los nombres y logos son de sus dueños. Si una app oficial cambia por dentro, esto puede dejar de funcionar.

---

*Dedicado a mi abuela, jefa de producto y única usuaria.* 💜
