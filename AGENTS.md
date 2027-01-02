# DUAL Motion — guía para IAs (y personas) que trabajan en este repositorio

Responde y comenta siempre **en español** (el dueño escribe en español, a menudo desde el teléfono).
Actualiza este archivo con cada cambio que mueva piezas.

## Qué es

App de **animación** para Android inspirada en la forma de trabajar de Macromedia (la animación de Flash 8 y el
dibujo vectorial de FreeHand), repartida en **dos teléfonos que funcionan como uno** (sistema ChronOS, carcasa 3D).
El nombre "Macromedia" o "Flash" **no aparece en la interfaz**: es la inspiración, no la marca.

| Papel | Teléfono | Qué muestra |
|---|---|---|
| **Principal** (`view`, arriba) | Redmi 9S | Herramientas, **línea de tiempo**, propiedades. La **vista previa** de la animación se reproduce aquí **a pantalla completa**. |
| **Extendido** (`edit`, abajo) | Poco M8 Pro | **La mesa de trabajo** (escenario): dibujar, seleccionar, mover, zoom con dos dedos. |
| **Un solo teléfono** (`solo`) | cualquiera, **siempre parado** (mitad y mitad) | Arriba lo del principal en angosto (tira de herramientas, pestañas Línea de tiempo / Propiedades, reproducción, herramientas de fotograma); abajo la mesa. `buildHalf`. |

Las dos pantallas son UNA: lo repartido se comporta como un solo elemento.

Notch y cámara: la pantalla usa todo (`LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`), pero `keepClearOfCutout` corre
el contenido según `DisplayCutout` (y en un solo teléfono, parado, deja al menos 28 dp arriba); ese espacio queda
vacío.

## Reglas que no se rompen

1. **Paquete `cl.dualmotion`**: no cambiarlo (los teléfonos perderían la app y su trabajo). Es una app aparte de
   ChronOS (`cl.mesadoble`), con su propia conexión entre teléfonos.
2. **Java, sin AndroidX ni librerías externas.** `minSdk 28`, `targetSdk 34`, AGP 8.5.2.
3. **Cada envío a `main` compila y publica** `DualMotion.apk` en Releases (`.github/workflows/build.yml`).
   Antes de subir: `git fetch` + `rebase` sobre `main`. Cambios solo en `.md` no publican.
   Las versiones se compilan de a una (`concurrency`): si se unen varios cambios seguidos, sale una versión con todos.
4. La llave `app/debug.keystore` es fija (la misma de ChronOS) para que cada versión se instale encima.
5. Textos para el usuario en español de Chile, cortos. Comentarios del código en español.

## Mapa del código (`app/src/main/java/cl/dualmotion/`)

- `MotionActivity` — elige el papel (pref `role`), arma las pantallas, paneles, vista previa a pantalla completa,
  reproducción (`Choreographer`), menú, conexión, guardado automático (`files/actual.json`).
- `MDoc` — el documento: capas (0 = la de arriba) × fotogramas clave (`TreeMap`), formas `Shape` (nodos Bézier:
  x, y, manilla de entrada, manilla de salida), largo por capa (`len`). Órdenes `apply({op…})` y deshacer
  (cada paso guarda la capa tocada o el documento entero).
  Cada `Key` es como una instancia: sus formas se mueven juntas con `tx, ty, sx, sy, rot, alpha` alrededor de
  `px, py`. `tween` = interpolación de movimiento hasta el clave siguiente, con curva `ease` (Bézier de (0,0) a
  (1,1), puntos x1,y1,x2,y2) y `spin` giros extra. `MDoc.pose(L, f)` da lo que se ve en f (ya interpolado).
- `Files` — `.dmo` = ZIP con `documento.json` + `dmo.txt`; Guardar / Guardar como / Abrir con el selector de
  archivos de Android (SAF, permiso persistente; prefs `docUri`, `docName`). Al abrir se manda la orden `load`.
- `Render` — dibuja formas, capas con su pose (`Render.layer/pose/matrix`), fotogramas y papel cebolla; toques sobre formas (`hit`); suaviza trazos a mano alzada.
- `StageView` — la mesa: herramientas, zoom/encuadre con dos dedos, selección, subselección, pluma,
  transformación libre. Las herramientas de dibujo trabajan en coordenadas propias del clave (deshacen su pose).
- `PlayerBar` — barra de reproducción al estilo del control de video de ChronOS (fondo oscuro, botones redondos,
  ▶ rojo grande = vista previa a pantalla completa, barra de avance roja que mueve el cabezal con marcas en los
  claves de la capa actual, velocidad, repetir, papel cebolla). Va entre la línea de tiempo y la barra de
  herramientas de fotograma (● ○ ＋ − ↝ ✂).
- `TimelineView` — línea de tiempo dibujada a mano (nombres con ojo/candado/contorno, grilla, cabezal rojo).
- `State` — herramienta, colores, grosor, capa y fotograma actuales, papel cebolla (lo decide el principal).
- `Net` — conexión TCP por WiFi (puerto 47830) con anuncio UDP (47831), una sola fila de envío y latido cada 3 s, con
  **vinculación**: ver "Vinculación". Es el mismo archivo en DUAL Draw (cambian las constantes de arriba y `compat`):
  un arreglo aquí va también allá.
- `Vincular` — la ventana Conexión (equipos a la vista, elegir, desconectar, olvidar; Más… = nombre de este equipo e IP a
  mano) y la pregunta "«X» quiere conectarse".
- `LinkService` — servicio en primer plano (tipo connectedDevice) dueño de `Net`, para que la conexión siga viva
  con la pantalla en segundo plano. Atiende él mismo `moShow` (extendido: trae la mesa al frente), `moUpdate`,
  `moSnd`/`moSndReq`; lo demás va a la pantalla abierta (`attach`). `startOrNotify`: abre una pantalla desde
  segundo plano si hay permiso "mostrar sobre otras apps" (se pide en el extendido); si no, deja un aviso.
- Abrir desde segundo plano (Android 15): `LinkService.startOrNotify` pone antes una ventanita de 1 px (`blip`), porque
  el permiso "mostrar sobre otras apps" ya no basta sin una ventana visible. Además el manifiesto declara la meta-data
  `chronos.dual`: ChronOS (desde la versión de nov. 2026) abre DUAL Motion en el extendido cuando se abre en el principal.
- `Updater` — como en ChronOS: Releases de `edoloco/dual-motion`, descarga `DualMotion.apk`, `PackageInstaller`.
  "Actualizar los dos" manda `moUpdate`; el otro descarga e instala solo y responde con `moMsg`.
- `Sounds` — sonidos: original en `files/sonidos/id.ext`, PCM 16 bits estéreo 44,1 kHz en caché (`id.pcm`),
  picos cada 10 ms para la forma de onda, mezcla (`Plan` + `mix`) y `Player` (AudioTrack; la imagen sigue a lo que
  ya sonó). Traspaso: `moSnd {id,ext,i,n,d(base64)}` por la misma fila, antes de las órdenes que lo usan.
- `Export` — MP4: cada fotograma se dibuja en un Bitmap y pasa por OpenGL (`Export.Gl`) a la superficie del
  codificador H.264 con su tiempo exacto f/fps (`eglPresentationTimeANDROID`); AAC con la mezcla. No volver a
  `lockCanvas`: así el tiempo es el del reloj, el codificador ve cientos de fps, se salta fotogramas y el sonido
  se descalza. Queda en Películas › DUAL Motion (MediaStore; en Android 9 archivo + permiso).
- `Export.png` — un fotograma de la escena como PNG (☰ › Exportar este fotograma…, o mantener presionado un
  fotograma en la línea de tiempo › Exportar como imagen). Tamaño normal/doble/cuádruple (máx. 4096 por lado),
  fondo blanco o transparente. Dentro de un símbolo se exporta la escena en `st.rootFrame()`. Las imágenes se
  cargan en segundo plano, se dibuja en el hilo de la pantalla y se guarda en segundo plano en Imágenes ›
  DUAL Motion (`publishStream`, compartido con el MP4).
- `Ui` — los colores de la interfaz (variables del tema), paneles, botones de símbolo (nombre al mantener), íconos de herramientas.
- `Theme` — temas de la interfaz (☰ › Tema de la interfaz): **chronOS** (el original), **formal** (gris) y **oscuro pro**
  (gris oscuro con azul). Cada equipo recuerda el suyo (pref `tema`). Ver "Temas de la interfaz".

## Vinculación (con quién se conecta)

- **Nunca se conecta con un equipo que nadie eligió.** Uno elige al otro en la lista; al otro le sale la pregunta (o un aviso
  si la pantalla no está a la vista). Aceptado, los dos guardan una clave común (prefs `peers`) y desde ahí se reconectan
  solos con el último usado de ese papel (`last:PAPEL`). Así caben varias parejas en la misma red. Conectado = ocupado:
  nadie le quita la conexión a nadie.
- Cada equipo: `devId` al azar, nombre (`devName` o el del sistema) y un número de 3 cifras, porque hay muchos iguales.
- Papeles que se conectan: `Net.compat`. "Enviar al PC" es el papel de paso `envio`, con una `Net` propia.
- **Firewall de Windows**: en redes "públicas" (las nuevas y la zona WiFi de un teléfono) no entra nada al PC que no sea
  respuesta. Por eso: al anuncio del PC se le contesta directo; un teléfono que elige un PC pone `want` en su anuncio y el PC
  llama; y si no se ve a nadie con la lista abierta, `sweep` saluda a las 254 direcciones de la red. Ningún camino puede
  depender de que el PC reciba una llamada ni de que el teléfono sea quien da internet (así fallaba hasta ene. 2027).
- Lo que no se arregla desde aquí: redes que separan a los equipos entre sí (invitados, algunas zonas WiFi).
- Versiones sin vinculación no se conectan: se les manda un `moMsg` que pide actualizar y salen en la lista como "anterior".
- Prueba: `desktop/test/red.py` (Linux, root): cuatro equipos simulados, un celular que da la red y dos PC con firewall.

## Sincronía (igual que DUAL-Draw)

- El **extendido es dueño del documento**: aplica cada orden con `doc.apply` y la reenvía `{t:"mo", op…}`.
  El principal aplica las mismas órdenes en el mismo orden (y así tiene la misma pila de deshacer).
- El principal **pide** órdenes: `{t:"moReq", op:{…}}`.
- Al conectarse, el extendido manda `moFull {doc}`; el principal manda su `moState`.
- `moState {tool, sc, fc, sw, l, f, on, ap?}`: `ap` = "s"/"f"/"w" aplica trazo/relleno/grosor a lo seleccionado.
- `moPlay {on, f}` y `moTick {f}` (cada 1 s): cada teléfono corre su propio reloj y se corrige.
- `moCmd {c}`: `delSel`, `front`, `back`, `up`, `down`, `fit` (la selección vive en la mesa). `moPick` (cuentagotas), `moSel {n}`.
- **Mesa visible**: el principal manda `moShow` al abrirse (o al conectarse) y `moHide` al irse a segundo plano
  (no si solo abrió un selector de archivos o un permiso: `keepStage`). El extendido responde `moVis {on}` y con
  `moHide` hace `moveTaskToBack`. El principal muestra "mesa a la vista / oculta (toca para mostrarla)".
- El sonido suena solo en el principal (o en solo), nunca en la mesa.
- Que la mesa aparezca en distintos teléfonos (Xiaomi bloquea abrir pantallas desde segundo plano): el principal
  pide `moShow` y lo repite 2 veces cada 2,5 s si no llega `moVis {on:true}`; el extendido siempre intenta
  `startActivity` y, si a los 1,5 s no se ve, deja un aviso con pantalla completa (`setFullScreenIntent`). La mesa
  puede salir sobre la pantalla de bloqueo (`setShowWhenLocked`, `setTurnScreenOn`). Al encender el extendido,
  `LinkService.Boot` deja la conexión escuchando. ☰ › Permisos para la mesa: en Xiaomi abre "Otros permisos"
  (ventanas emergentes en segundo plano, pantalla de bloqueo) e Inicio automático.
- Toques fantasma en la mesa (como en DUAL-Draw): la palma (toque > 20 mm) y los toques que empiezan a menos de
  4 dp del borde no hacen nada; con lápiz o pincel, un toque de menos de 120 ms sin mover no deja un punto.

### Órdenes del documento
`add {l,f,s}`, `set {l,f,is,ss}`, `del {l,f,is}`, `order {l,f,is,to}`, `key {l,f,blank?}` (F6/F7),
`frame {l,f}` (F5), `delFrame {l,f}`, `clearKey {l,f}`, `layer {l,name?,vis?,lock?,out?}`, `layerAdd {at}`,
`layerDel {l}`, `layerMove {l,to}`, `fps {v}`, `new`, `load {doc}`, `undo`, `redo`,
`xf {l,f,x?,y?,sx?,sy?,r?,a?,px?,py?}` (pose del clave), `tween {l,f,on}`, `ease {l,f,c:[x1,y1,x2,y2]}`, `spin {l,f,n}`,
`sndAdd {id,name,ext,dur}`, `layerAdd {at,audio:1}`, `clipAdd {l,c}`, `clipSet {l,i,c}`, `clipDel {l,i}`,
`clipSplit {l,i,t}` (clip `c = {s, at, in, len, v}` en ms). Las capas de sonido (`Layer.audio`) solo aceptan
órdenes `clip*` y `layer`; no alargan la animación (`length()` mira solo las de dibujo).
Dibujar en un fotograma después del final de la capa crea ahí un clave vacío (como en Flash).
En los intermedios se interpola la pose del clave **y también el contenido** (`MDoc.between`): si los dos claves
tienen la misma cantidad de formas y cada par es la misma (mismo símbolo o mismos nodos), se interpolan posición
(lo movido con Selección), nodos, grosor y colores. Queda en caché por capa y `MDoc.version`. La mesa toca lo que
se ve (`MDoc.shown`) y toda edición en un intermedio crea ahí un clave con lo interpolado (`editAt`), como en
Flash; la interpolación sigue a los dos lados y los símbolos siguen su ciclo donde iban.
Interpolación como en Flash 8: va del clave del tramo al **siguiente fotograma clave**, que es la referencia (lo
que se anima hacia él). En la línea de tiempo el tramo violeta incluye el clave final y la flecha sale del punto
del clave inicial y llega con la punta al punto del clave final (punteada si falta). `tween` sin clave final crea
uno al final del tramo (o 1 s después) y el principal lleva el cabezal ahí (`createTween`). `xf` o F6 en medio de una interpolación crean
ahí un clave con la pose interpolada.

## Herramientas (etapa 1)

Selección (mover, marco), Subselección (nodos y manillas), Transformación libre (lo elegido; con todo elegido, el clave: dentro = mover,
manillas = escalar, por fuera de las esquinas = girar; escala y giro alrededor del centro), Pluma (tocar = recto, arrastrar = curva, primer punto
= cerrar, último punto o "✓ Terminar" = terminar), Línea, Rectángulo, Óvalo, Lápiz, Pincel (usa el color de
relleno), Cubo de pintura (como el balde de DUAL-Draw, pero vectorial; `Fill`): pinta lo que se ve en colores, toma la
zona del color tocado con **tolerancia** (`State.tol`, 0–120), cierra **huecos** (`State.gap`, px de la mesa:
engrosa las líneas, inunda y vuelve a crecer hasta la línea) y puede mirar solo esta capa o todas (`State.fillAll`).
La zona pasa a ser una forma de relleno sin trazo (con huecos por `Shape.sub`, par-impar) que **reemplaza** a los
rellenos que cubre (orden `fillArea {l,f,s,at,rm}`, un solo paso de deshacer): repintar una zona la cambia entera,
sin dejar borde. Si cubre justo un relleno, solo le cambia el color. Tocar sobre una línea no hace nada. Las
opciones aparecen en el panel derecho del principal al elegir el cubo.
Pincel (como en Flash pinta RELLENO: el trazo pasa a imagen y vuelve como forma de relleno sin línea, `Brush.paint`;
modos `State.brushMode`: Normal, Pintar rellenos = bajo las líneas, Pintar detrás, Pintar dentro = recortado al
relleno donde empieza; va con la orden `fillArea`), Borrador (borra por donde pasa, como un pincel, `Brush.erase`:
a los rellenos se les resta el trazo y las líneas se cortan donde pasa; modos `State.eraseMode`: Normal, Solo
rellenos, Solo líneas, Grifo = figura entera; orden `replace {l,f,rep:[{i,ss}]}`, un solo deshacer; no borra
símbolos), Bote de tinta, Cuentagotas, Borrador (borra formas enteras), Mano.

## Colores

- Tocar dos veces la muestra de trazo o relleno abre el **mezclador** (`ColorMixer`, como el de Flash): cuadro de
  saturación/brillo, barras de tono y transparencia, color anterior/nuevo, código hexadecimal (RRGGBB o AARRGGBB),
  "Muestras clásicas…" (los 216) y "＋ Mis colores".
- Paleta del panel (`Palette`): 14 colores editables + una fila de 7 "Mis colores" (casillas "+" vacías). Tocar =
  usar; mantener = editar / quitar / volver al original. Se guarda en el teléfono (pref `palette`).

- Cuentagotas (`State.pick`): de una forma sin línea visible (los rellenos del cubo y del pincel llevan trazo 0 y
  grosor 0) toma solo el relleno; el color y el grosor de la línea quedan como estaban. `State.width` nunca es 0.

## Imágenes

- Se eligen SIEMPRE en el principal (botón 🖼 de la barra de abajo o ☰ › Importar imagen; en el extendido solo
  avisa). `Images.importUri`: se achica a 2048 px de lado como máximo, se guarda como PNG (si tiene transparencia) o
  JPEG en `files/imagenes/id.ext`, viaja al extendido en trozos (`moImg`, `moImgReq` para pedir una que falta) antes
  de las órdenes `imgAdd {id,name,ext,w,h}` y `add` con la forma imagen.
- En el documento: biblioteca `MDoc.images` y objeto `Shape.img` (rectángulo n[0],n[1] – n[2],n[3]). Se mueve con
  Selección, se escala o gira con Transformación libre, se interpola, puede ir dentro de un símbolo y se guarda en
  el `.dmo` (`imagenes/`). Como en Flash, las herramientas de pintar no la tocan (`Shape.isObj()`: símbolos e
  imágenes): cubo, borrador, bote de tinta, cuentagotas y subselección la ignoran.

## Símbolos gráficos

- `MDoc.Symbol {id, name, layers}`: un dibujo con su propia línea de tiempo. En la escena se pone como
  **instancia**: una `Shape` con `sym` (id), posición en `n[0], n[1]`, `first` (fotograma con que empieza) y
  `loop` (0 repetir, 1 una vez, 2 un solo fotograma). La instancia muestra `MDoc.symFrame(inst, elapsed, largo)`,
  donde elapsed = fotogramas que lleva su clave (`Pose.frame - Pose.keyFrame`): así un mono que camina por dentro
  se repite en ciclo mientras la capa se interpola de izquierda a derecha. Al copiar un clave más adelante (F6 o
  `xf` en medio de una interpolación) las instancias avanzan `first` para no volver a empezar.
- `toSym {l,f,is,id}`: lo elegido pasa a un símbolo nuevo (centrado en su punto de registro) y queda una instancia.
- Toda orden de capas y fotogramas puede llevar `sym`: actúa sobre la línea de tiempo de ese símbolo
  (`MDoc.timeline(sym)`); dentro de un símbolo el deshacer guarda el documento entero. Sin sonido en símbolos.
- `Render` busca los símbolos en el documento de su hilo (`Render.use(doc)`), dibuja instancias recursivamente
  (hasta 8 niveles) y mide/toca instancias por su rectángulo (`instBounds`, `Render.at(elapsed)`).
- **Editar en el lugar**: doble toque con Selección sobre una instancia (o "✎ Editar el símbolo"). `State.sym` = id,
  `pl, pf, pi` = capa, fotograma e índice de la instancia en la escena. La mesa dibuja la escena atenuada y el
  símbolo encima con la matriz de su instancia (`StageView.base`); la línea de tiempo muestra las capas del
  símbolo. Volver: doble toque fuera, chip "↩ Escena 1" en la mesa, o tocar la ruta arriba en el principal.
  El extendido pide entrar/salir con `moEnter {l,f,i}` / `moExit` (el estado lo decide el principal).
- Panel derecho: "◈ Convertir en símbolo" o, con un símbolo elegido, Repetir / Una vez / 1 foto, Editar y
  Separar (`moCmd` `toSym`, `loop0..2`, `editSym`, `breakSym`). `moSel {n, sym, lp}`.
- `breakApart {l,f,is}` (Separar, como Modificar › Separar de Flash): la instancia se cambia por el dibujo que
  muestra en ese fotograma, con las poses de las capas del símbolo aplicadas (`MDoc.flatten`). El símbolo sigue
  en el documento.
- Como en Flash, un símbolo no se edita desde la escena: el cubo no lo pinta ni lo usa como borde, el borrador,
  el bote de tinta, el cuentagotas y la subselección lo ignoran. Se mueve, se transforma y se borra (Selección + ✕).

## Cerrar

⏻ en el encabezado del principal o ☰ › Cerrar DUAL Motion: guarda, manda `moQuit`, apaga el servicio y cierra
en los dos teléfonos.

## Línea de tiempo (principal)

- Mover fotogramas clave (como en Flash): tocar un clave para elegirlo y arrastrarlo por su fila; un marco
  naranjo muestra dónde queda. Orden `moveKey {l,f,to}` (si ahí había un clave, lo reemplaza; mover el primero
  deja fotogramas vacíos antes). La barra de abajo lleva las teclas de Flash: "● F6", "○ F7", "F5 ＋" (insertar,
  o extender la capa hasta el cabezal si está más allá del final), "F5 －" (quitar).
- Escenas / película (como Flash 8; `Movie`, sección "escenas" de `MotionActivity`): la película es una lista
  de escenas (`Movie.scenes`, las "disponibles"), su orden de reproducción (`Movie.order`; una escena puede
  quedar fuera) y pistas de música (`Movie.tracks`, ms desde el comienzo de la película). SOLO la escena que se
  edita está en memoria (es `doc`); cada escena vive en `escenas/ID.json` (+ miniatura `ID.jpg`) en el dueño
  (extendido o solo), con índice `pelicula.json` (ficha de cada escena: largo, fps, tamaño, peso estimado,
  `rev`, y sus sonidos para armar el plan de audio sin abrirla). La foto de recuperación ES el archivo de la
  escena actual (el viejo `actual.json` se migra a la escena 1). Cambiar de escena: se guarda la que se deja
  (`snapshot(true)`, miniatura) y se abre la otra de corrido (`loadSceneDoc`); símbolos, sonidos e imágenes son
  de toda la película (pasan a la escena abierta; la versión del símbolo de la escena que se deja gana).
  Mensajes: principal→dueño `moScene {a:{a: open|new|dup|del|rename|order|split|trackAdd|trackClip|trackDel|
  thumbs|adopt|newMovie, …}}`, `moScnReq {id}`; dueño→principal `moProj {p}` (índice), `moThumb {id, d}`,
  `moFile {k, id, rev, i, n, d}` (`FileXfer`: escenas al principal "scn", al dueño "put"/"putThumb"). El
  principal guarda copias en cache/escenas y las pide solo cuando hace falta (`withScenes`: ver o exportar la
  película, guardar el .dmo); `uid` de la película invalida copias viejas. Administrador: tocar el nombre de la
  escena (o ☰ › Escenas): tarjetas con miniatura, peso (barra: `Movie.weight` / `Movie.budget()` = 1/3 de la
  memoria de la app; verde <50 %, amarilla <80 %, roja; aviso al pasar 80 %), ＋ nueva, ✕ borrar, mantener para
  renombrar/duplicar/sacar de la película; "Dividir en el fotograma N" (`splitSceneOwner`: la parte de después
  se arma aparte con `MDoc.dropBefore` y esta escena termina con la orden `trimEnd`); línea de tiempo de la
  película (mover antes/después); pistas (arrastrar trozos, volumen, empieza en…). "Ver película"
  (`playMovie`): a pantalla completa en el principal, escena por escena, abriendo la siguiente en otro hilo
  (máx. 2 en memoria), sonido = `Movie.plan` (escenas corridas + pistas). Exportar video = la película
  (`Export.startMovie`: cada escena se abre solo mientras se dibuja; tiempos continuos; tamaño de la primera).
  Con dos teléfonos el administrador se reparte (`moScenesUi {on}`, se abre y cierra en los dos): en el
  principal las escenas disponibles (`buildScenesTop`, más ver/exportar); en el extendido la línea de tiempo de
  la película y las pistas (`buildScenesBottom`; "Ver película" manda `moCmd playMovie` al principal). En
  solo, todo junto.
- Ver la película (`movieTick`): el reloj y el sonido esperan (`mHold`) a que la escena esté abierta; la que no se puede
  abrir se salta diciendo cuál y por qué (`movieBad`), y si no se puede ninguna, avisa y cierra. Antes el reloj seguía y
  quedaba todo en negro. ❚❚ / espacio = pausa (`pauseMovie`). En el PC, si caben en `Movie.budget()`, quedan todas abiertas.
- Unir escenas (Escenas › Unir en una línea de tiempo…; acción `join`, `joinScenesOwner` + `Join`, Java puro): arma una
  escena NUEVA con las de `Movie.order` una tras otra y la película pasa a ser esa. **Las originales no se tocan**: quedan en
  la lista y `unjoin` ("Volver a las escenas separadas") repone el orden (`Movie.joined`, `Movie.before`). Capas de igual
  nombre y en el mismo orden comparten fila (subsecuencia común más larga). Con fps distintos queda la mayor: se reparten
  los claves y los símbolos animados pasan a una copia "(12 fps)". Todo se arma en el hilo de disco; si algo falla, nada cambia.
- Una escena con el archivo dañado no se abre (`loadSceneDoc` devuelve false): abrirla vacía la sobrescribía.
- Prueba de lo anterior: paso `pelicula` de `desktop/test/run.sh` (compara la unida con las originales píxel a píxel).
- Reordenar escenas: en las tarjetas (arriba) y en la línea de tiempo de la película (abajo), mantener ~0,4 s
  vibra (`buzz`, permiso VIBRATE) y la tarjeta sigue al dedo; al soltar va al lugar de la más cercana
  (`dragToReorder`; acciones `sceneSort` para las disponibles y `order` para la película). Toque corto =
  `performClick`, mantener sin mover = `performLongClick` (menú).
- Transformación libre: manija redonda de giro (⟳) sobre el lado de arriba del cuadro (`rotHandle`), muestra
  los grados mientras gira y se pega cada 15° al pasar cerca (±3°).
- Símbolo dentro de símbolo: se puede entrar a editar un símbolo que está dentro de otro (doble toque, como
  siempre). `State`: `sym` = el que se edita; `pl/pf/pi` = dónde está su instancia, dentro de `psym` (la escena
  "" o el símbolo de afuera); `outer` = los niveles de más afuera (del de la escena hacia adentro); `chain()` los
  da todos; `rootFrame()` = fotograma de la escena (para reproducir, el fondo atenuado y el cubo). Salir (↩ o
  doble toque fuera) sube UN nivel. La mesa encadena las matrices de todas las instancias (`chainMatrix`) y de
  fondo dibuja la escena atenuada y, si hay anidación, también el símbolo de afuera atenuado sin la instancia.
  El encabezado muestra la ruta "Escena › ◈ A › ◈ B". No se puede abrir un símbolo que ya está abierto más afuera.
  Tocar una instancia (`Render.hit`): vale todo lo que ocupa el símbolo en CUALQUIERA de sus cuadros
  (`symbolArea`, guardado por versión) y como mínimo un cuadro de ±12 alrededor de su punto de registro. Antes
  solo contaba el cuadro visible: si estaba vacío, el área se reducía a un cuadradito y no se podía volver a
  entrar a editarlo.
- Cubo de pintura (`Fill`): (1) el relleno se mete bajo las líneas hasta la mitad de la línea más delgada
  (`underPx`, 2–10 px), solo sobre lo que no es la zona tocada: así no quedan rendijas ni cuñas blancas en las
  esquinas por el borde suavizado; (2) `absorbPockets` suma los bolsillos chicos y cerrados que dejan los trazos
  a mano al cruzarse en una esquina; (3) con huecos cerrados, la zona se devuelve de a un píxel por la franja
  pegada a las líneas (llega al fondo de las puntas sin salir por el hueco); (4) en la mesa, un toque que se
  movió un poco igual pinta (hasta 24 dp, en el punto donde se tocó) y, si la pintura se escapa, se reintenta
  cerrando huecos de 3, 6 y 10 dp (como "cerrar huecos pequeños" de Flash) antes de avisar.
  (5) la máscara se dibuja sobre TRANSPARENTE, no sobre blanco: una figura blanca (sin contorno) sobre el
  escenario blanco era igual al fondo. Pintar el fondo vacío no cambia el color de ningún relleno existente.
- GIF animado (`GifReader`, Java puro, probado píxel a píxel contra Pillow: transparencia, desecho 2 y 3,
  entrelazado, paletas locales, cuadros parciales): al importar una imagen que es GIF con varios cuadros, cada
  cuadro se guarda como PNG de la biblioteca (uno por uno; en los teléfonos, máx. 400) y la orden `gifAdd {images, frames:[{img, o,
  n}], name, at, f, x, y, w, h}` crea una capa nueva con un clave por cuadro desde el cabezal (cada cuadro dura lo
  que en el GIF, a los fps del documento). Un GIF de un cuadro entra como imagen normal. `Images.sendFile` ahora
  va en otro hilo, de a poco; el caché de imágenes suelta las menos usadas al pasar 1/6 de la memoria.
- Regla: con dos teléfonos los archivos (sonido, música de pistas, imagen; abrir/guardar) se eligen SIEMPRE en
  el principal. Un botón tocado en el extendido llama `pickOnPrincipal(qué)` → `moCmd {c:"pick:audio|track|
  image"}` y el principal abre el selector (`pickHere`); el archivo luego viaja al extendido.
  .dmo: documento.json (escena actual) + pelicula.json + escenas/ID.json|jpg + sonidos (también de pistas) +
  imágenes; un .dmo de antes se abre como película de una escena. Nuevo documento = película nueva.
- Documentos grandes (un usuario con 730+ fotogramas llegó a ~100 MB de JSON y la app se caía por memoria en un
  Redmi 14C, 256 MB): NUNCA armar el documento entero como texto ni como árbol JSON. Guardar: `DocIO.capture`
  (en el hilo de la pantalla: solo referencias a las formas y las cabeceras) + `Capture.writeTo(Writer)` en otro
  hilo, de corrido al archivo (foto de recuperación y .dmo). Abrir: `DocIO.read` / `MDoc.loadStream(Reader)`, un
  lector JSON propio que arma cada clave apenas la lee. Deshacer: `Step` guarda copias de la estructura
  (`Layer.dup`, `Key.dup`, `Symbol.dup`) que apuntan a las mismas formas: regla, una forma que ya está en el
  documento no se modifica (los cambios se hacen sobre `copy()`); los trozos de sonido sí se copian. 100 pasos.
  Pendiente: `moFull` (al conectar dos teléfonos) y abrir desde el principal todavía mandan el documento como un
  solo JSON.
  (2) La mesa guarda como imagen (tamaño de pantalla) lo
  de abajo, la capa actual y lo de arriba (`StageView.buildCache`, 120 ms después de que cambie documento,
  fotograma, capa, zoom/posición, papel cebolla o llegue una imagen: `Images.gen`); cada cuadro pega las
  imágenes y dibuja en vivo solo el trazo/selección. La capa actual va en vivo si se está moviendo, borrando,
  editando nodos o transformando (`curCacheable`). Sin caché al reproducir y dentro de un símbolo.
- Errores: `Crash` guarda el error (pila, versión, teléfono, memoria) en `ultimo-error.txt` antes de cerrarse y
  lo muestra la próxima vez con "Copiar detalle". La repetición del diario al abrir corta si falta memoria.
- Guardado continuo (`MotionActivity`, sección "guardar"): el dueño del documento (extendido o solo) agrega cada
  orden aplicada a `diario-N.jsonl` desde un hilo de disco (`disk`, un solo hilo: el orden se respeta). La foto
  completa `actual.json` (con `_jgen` = N) se toma solo cada 400 órdenes, al deshacer/rehacer, al abrir/nuevo, al
  pasar a segundo plano o al cerrar, y espera a que haya 2 s sin cambios (`doc.toJson()` es lo caro). Al abrir:
  foto + órdenes de los diarios N.. en orden (se recupera aunque la app se haya caído); los diarios < N ya están
  en la foto y se borran. Ya no se serializa el documento entero cada 1,5 s.
- Guardado automático en el .dmo (principal o solo): si el documento ya tiene archivo (`docUri`), 6 s después del
  último cambio y al ir a segundo plano o cerrar; `Files.autoWrite` toma el JSON y escribe el zip en otro hilo
  (`Files.zip`, sincronizado con el guardado a mano). Encabezado: "•" pendiente, "✓" guardado. Se apaga en
  ☰ › "Guardar solo en el archivo .dmo" (pref `autoFile`).
- Efectos (como Photoshop / filtros de Flash 8): cada objeto (`Shape`: forma, símbolo o imagen) puede tener
  resplandor exterior (`glowC` color con opacidad, `glowS` tamaño, `glowI` intensidad 0,25–3; JSON "gl") y sombra
  paralela (`shadC`, `shadS` desenfoque, `shadD` distancia, `shadA` ángulo de la luz, 120° = arriba a la izquierda;
  JSON "sh"). `Render.effects` dibuja la silueta del objeto entero (`Tools.sil`: todo de un color con
  `BlurMaskFilter`; las imágenes por su transparencia con `extractAlpha`) en una capa con la opacidad del efecto:
  la sombra corrida (NORMAL) y el resplandor solo por fuera (OUTER, una pasada por cada 1 de intensidad). No en
  papel cebolla ni modo contorno. Se interpolan en `lerpShape` (el ángulo por el camino corto). Panel "Efectos"
  en propiedades (con algo elegido); el principal manda `moCmd {c:"fx", fx}` y la mesa aplica `StageView.setFx` a
  todo lo elegido (orden `set`). `moSel` lleva los efectos del primero elegido (`fx`).
- Efectos de la **capa** (`Layer.fx`, clase `MDoc.Fx`, la misma base de `Shape`; JSON "gl" y "sh" en la capa; orden
  `layer {l, fx}`): lo que ofrece de fábrica el panel ("Toda la capa" / "Solo lo elegido", `fxOfSel`). Los lleva todo lo que haya
  en la capa, sin interpolarse. `Render.under` toma la silueta de la capa entera, la desenfoca una vez y la pinta debajo: no
  se acumula donde las figuras se enciman, y el ángulo y las medidas no cambian aunque el clave esté girado o estirado.
  Un objeto con efecto propio usa el suyo (`Tools.own`), por separado en sombra y resplandor: así los proyectos antiguos se
  ven idénticos. Para dibujar una capa usar `Render.layer`, no `Render.pose`. Separar un símbolo pasa los efectos de sus
  capas a los objetos; al unir escenas, capas con efectos distintos no comparten fila. En la línea de tiempo, "fx" junto al nombre.
  La Switch los conserva al guardar, sin dibujarlos. Prueba: paso `efectos`.
- Grabar voz (`recordVoice`, botón 🎙 de los controles y ☰ › Grabar voz; en el extendido manda `moCmd rec`):
  siempre en el principal/solo, permiso RECORD_AUDIO (código 11). MediaRecorder AAC mono 44,1 kHz a un .m4a del
  caché, medidor de nivel con getMaxAmplitude. Empieza en el fotograma del cabezal; opción de reproducir la
  animación mientras (sin bucle y, salvo que se pida, sin los otros sonidos: `recMute`). Al detener:
  `Sounds.adoptFile` (lo mueve con id nueva, revisa que se lea y mide la duración) → `sndAdd` + `placeSound` en ese
  fotograma (capa de sonido libre o nueva, nombre "Voz N"). Si la app pasa a segundo plano se guarda lo grabado.
- Biblioteca (`openLibrary`, botón 📚 de los controles y ☰ › Biblioteca; en el extendido manda `moCmd library` y se
  abre en el principal): pestañas Símbolos / Imágenes / Sonidos con buscador (sin tildes ni mayúsculas, `norm`),
  miniaturas (`Render.symbolThumb`, `Images.thumb`). Tocar = poner (`placeSymbol` centrado con `Render.symbolBox`,
  evita ciclos con `symContains`; `placeImage`; `placeSound` en el cabezal). Mantener = renombrar (`symName`,
  `imgName`, `sndName`). Aún no borra elementos (la biblioteca es común a escenas que pueden no estar cargadas).
- Importar imagen, a prueba de teléfonos con poca memoria: Android puede cerrar la app mientras está abierto el
  selector. Antes el principal volvía en capa 0 / fotograma 0, se lo mandaba al extendido y la imagen se rechazaba
  si esa capa era de sonido (con aviso de "agregada" igual). Ahora: `onSaveInstanceState` guarda `st` ("dmSt") y se
  restaura en `start`; `whenReady` deja la orden pendiente hasta que el principal tenga conexión y el documento
  (`docReady`, al llegar `moFull`); `drawTarget` elige una capa de dibujo que sirva (o crea una); el archivo viaja
  ANTES que las órdenes (`Images.afterSends`); si una orden `add` pedida falla, el extendido responde `moMsg`.
- Herramienta Texto (`State.TEXT` = 14; se muestra después de la Pluma por `State.ORDER`, los números no cambian
  porque van guardados). `Shape.txt` + `tsize`, `tfont` (0 sin serifa, 1 serifa, 2 máquina, 3 manuscrita/"casual"),
  `tstyle` (1 negrita, 2 cursiva); JSON "tx","tz","tf","tb". Es un objeto (`isObj`): no lo tocan cubo de zonas,
  pincel, borrador ni subselección; se toma por su rectángulo (`Render.textRect`, desde la esquina n[0],n[1]).
  Color = relleno (el cubo encima lo repinta entero; cambiar relleno/trazo/grosor con él elegido); trazo = borde.
  Tamaño se interpola; al separar un símbolo se escala. Tocar con Texto (o doble toque con Selección sobre un
  texto) → `Host.textAt`; en dos teléfonos la mesa manda `moText {i,x,y,s}` y el cuadro para escribir se abre en
  el PRINCIPAL (`textDialog`); vacío = borrar. Recuerda letra/tamaño/estilo en prefs (txtFont/txtSize/txtStyle).
- Botonera de la mesa (`addStageBar`, a la derecha de la mesa en el extendido y en el modo solo), dos columnas:
  lo seleccionado ⏫ al frente, ▲ subir un lugar, ▼ bajar un lugar, ⏬ al fondo, 🗑 borrar; y ↶ ↷ ⏯ ⧉ 📋.
  Orden `order {is, to: front|back|up|down}`; `MDoc.reorder` da la permutación (la misma en la mesa para que la
  selección siga a los elementos y se pueda tocar varias veces). En el principal también △ ▽ junto a ▲ ▼.
  La barra de fotogramas del principal (F6, F7, F5＋, F5－, ⏯, ↝, ✂, 🖼) reparte el ancho con pesos para que todo
  quede a la vista (en el modo solo va con desplazamiento). El portapapeles de fotogramas se comparte: al copiar se
  manda `moClip {c}` al otro teléfono.
- Sonidos largos (p. ej. 17 min ≈ 180 MB de PCM): el PCM nunca está entero en la memoria de Java. `Sounds.decodeTo`
  decodifica y cambia a estéreo 44.1 kHz sobre la marcha (`Resampler`) escribiendo `id.pcm`, y `Sounds.Pcm` lo
  lee con memoria mapeada (`FileChannel.map`). `sendFile` manda en un hilo, de a poco (espera mientras
  `Net.queued() > 6`) y no dos veces el mismo; `Files.read` abre el .dmo de corrido, sin cargarlo entero.
- Agregar sonido (`importSound` → `placeSound`): pregunta si empieza en el cabezal o en el fotograma 1 (música de
  fondo). Nunca encima de otro sonido: si la capa de sonido elegida tiene ese tramo libre va ahí; si no, crea una
  capa de sonido nueva con el nombre del sonido, que queda elegida. Avisa si dura más que la animación. No dentro
  de símbolos (el audio es de la escena).
- Volumen: cada trozo (`Clip.vol`) y cada capa de sonido (`Layer.vol`, JSON "v", orden `layer {vol}`), de 0 a
  200 %; la mezcla usa el producto. En propiedades, "♪ Nivel de audio" aparece al elegir una capa de sonido
  (barra de la capa y del trozo tocado); también en el menú de la capa y del trozo.
- Cortar sonido: corta al comienzo del fotograma del cabezal, marcado con una línea punteada roja y ✂ sobre el
  trozo. Mantener presionado un trozo lleva el cabezal al dedo antes de abrir su menú ("Cortar en el cabezal").
- Probar aquí (Enter de Flash): botón ⏯ en la barra de fotogramas, mantener presionado ▶ en la barra de
  reproducción, o Enter/espacio con teclado físico ("," y "." = fotograma anterior / siguiente). Reproduce en la
  mesa y en la línea de tiempo, con sonido, sin abrir la vista previa (`playHere`: `startPlay` + `moPlay`). Se
  detiene con ⏯/▶ otra vez, Atrás o tocando la línea de tiempo; el cabezal queda donde iba. Desde el extendido va
  como `moCmd c:"playHere"` al principal (el sonido suena allá).
- Sonido al pasar la aguja (como sonidos "Flujo" de Flash): `select()` llama a `scrub(f)`, que hace sonar con
  `Sounds.Scrub` un trocito de la mezcla (lo que dura un fotograma, 60–150 ms, con 5 ms de fundido). Un solo
  AudioTrack que se suelta a los 2,5 s sin uso; si se arrastra rápido salta a lo último. No dentro de símbolos ni
  en el extendido. Se apaga en ☰ › "Sonido al mover la aguja" (pref `scrub`).
- "⇪ Mesa" en el encabezado del principal (y ☰ › "Traer la mesa al frente"): `moShow {force:true}`; el servicio
  del extendido abre la mesa aunque crea que ya está visible, usando la ventanita de "Mostrar sobre otras apps"
  para que Android la deje salir desde atrás (p. ej. cuando quedó el escritorio de ChronOS delante), y reintenta.
- Copiar / pegar fotogramas (como Flash): menú del fotograma "Copiar fotograma", "Copiar varios fotogramas desde
  aquí…" (pregunta cuántos) y "Pegar …"; en la barra ⧉ (copiar el elegido) y 📋 (pegar en el elegido). El
  portapapeles vive en la principal (`MotionActivity.clip`, `{n, keys:[{o,k}]}` de `MDoc.copyFrames`): el primer
  fotograma se copia tal como se ve (pose interpolada, ciclo del símbolo avanzado), los claves de dentro tal cual;
  una interpolación que salía del tramo se corta. Sirve entre capas, dentro de símbolos y hacia fuera. Orden
  `pasteFrames {l,f,n,keys}`: guarda en f+n un clave con lo que se veía (para no cambiar lo de después),
  reemplaza los fotogramas f…f+n-1, alarga la capa si hace falta; no en capas de audio. Un solo deshacer.
- Mantener presionado el nombre de una capa: Renombrar, Eliminar capa, Insertar capa encima, Subir, Bajar,
  Ocultar/Mostrar, Bloquear.
- Encabezado: ＋ capa, − capa (elimina la actual), ♪ agregar sonido (crea una capa de sonido arriba de la actual si hace falta y pone
  el sonido en el cabezal). En las filas de sonido: arrastrar un trozo = moverlo (por fotogramas); arrastrar sus
  bordes = recortar; mantener = menú (cortar en el cabezal, llevar al cabezal, volumen, duplicar, borrar).
  ✂ en la barra corta en el cabezal.
- Botones ● y ○ con variante (mantener presionado): aquí, o "→" en el fotograma siguiente (y el cabezal avanza).
  Prefs `keyNext`, `blankNext`.

## Etapas

1. ✅ Base: papeles, documento capas × claves, dibujo vectorial, línea de tiempo con cabezal, reproducir
   sincronizado, papel cebolla, vista previa a pantalla completa en el principal, guardado automático.
2. ✅ Animación clásica: interpolación de movimiento (posición, escala, giro, alfa) con curva de aceleración y
   giros; transformación libre; guardar/abrir `.dmo`.
3. Símbolos: ✅ gráfico (con ciclo, una vez, un fotograma), instancias, editar en el lugar. Falta: panel de
   biblioteca, clip de película, botón, color/filtros por instancia.
4. Interpolación de forma, guía de movimiento, máscara, filtros, mezcla; operaciones entre trazados.
5. Publicar: ✅ MP4 con sonido y ✅ capas de sonido; ✅ fotograma suelto a PNG; falta GIF y secuencia PNG.
6. Acciones simples, video de referencia, Lottie.

## Chequeo rápido sin Gradle

`javac --release 17 -cp android.jar -d /tmp/out app/src/main/java/cl/dualmotion/*.java` (android.jar de API 28;
el código no usa `R`).

## Traspaso de escenas (FileXfer) — por qué llegaban rotas
- Antes cada `moScnReq` abría su propio hilo de envío: si el principal pedía dos veces la misma escena (reproducir
  la película y enseguida exportar), los trozos de las dos copias se mezclaban en el mismo `.part` y la copia podía
  quedar empezando a la mitad ("se esperaba '{' y vino '.'" al exportar).
- Ahora: una sola fila de envío (`FileXfer.ex`) sin duplicados (`queued`); cada trozo lleva `len`; `receive`
  exige trozos en orden y el tamaño final, y devuelve DONE / WAIT / BROKEN. En el principal, BROKEN pide la escena
  de nuevo (hasta 3 veces); `withScenes` no repite un pedido en curso (salvo que pasen 20 s). Si exportar falla,
  `dropSceneCopies` borra las copias para traerlas frescas; el error nombra la escena que no se pudo leer.

## Punto de giro (la bolita de Transformación libre)
- Se arrastra (`xfMode` 4, se toma antes que el cuadro); se pega a las 8 manijas y al centro; doble toque = al
  centro del dibujo. Op `pivot {px, py, cx, cy}`: cambia el punto en el clave vigente Y en todos los claves unidos
  a él por interpolación (si cada clave tuviera otro punto, el giro interpolado se correría), corrigiendo `tx/ty`
  con `MDoc.setPivot` para que nada se mueva.
- `MDoc.noPivot(k)`: clave sin transformar con px = py = 0 = "sin punto elegido" (se usa el centro del dibujo,
  `cx/cy`). Al interpolar, un clave así toma el punto del otro clave (antes el centro de giro viajaba desde 0,0).

## Exportar MP4: siempre dice qué hace y avisa si se traba
- `Export.Listener.step(what, n, total)` (método por defecto): pasos lentos que no son fotogramas — copia de la
  escena abierta, leer sonidos (`Movie.plan`), codificar el sonido (con %), iniciar el codificador y OpenGL, abrir
  cada escena, cargar sus imágenes (con %), terminar el video, guardarlo. El codificador de sonido ya no espera para
  siempre: si no entrega nada en 15 s después del final, error.
- Diálogo (`exportVideo`): texto del paso, reloj, y un vigilante cada 1 s: si el paso no cambia en 25 s (60 s para
  leer/codificar sonido) aparece en rojo qué paso se trabó y qué puede ser (extendido desconectado, codificador no
  compatible, memoria). Botón "Copiar detalle": versión, teléfono, Android, paso, tiempos, escenas que faltan y la
  pila del hilo `dm-exportar` (dice exactamente dónde está trabado).

## Paneles a voluntad (un solo teléfono)
- Botón ⤢ en el encabezado de `buildHalf` → menú: 0 Todo a la vista; 1 Solo herramientas (se ocultan línea de
  tiempo/propiedades, reproducción y controles; la mesa crece); 2 Mesa completa (sin nada arriba; botón flotante
  "⤡ Paneles" en la esquina de la mesa). `setPanels`, se recuerda en prefs `panelLvl`. En nivel 1, tocar una
  pestaña vuelve a 0 con esa pestaña.
- La botonera de la mesa (`addStageBar`) se pliega con la pestañita ▸/◂ AL COSTADO (prefs `barMin`), en los dos
  modos; plegada deja ↶ ↷ a la vista. Va dentro de un ScrollView: si la mesa es baja se desliza en vez de cortarse
  (con la pestaña encima quedaba más alta y en el extendido acostado se cortaban justo ↶ ↷).


## Papel cebolla
- `Render.onionLayer`: la cebolla de cada capa se dibuja justo antes que la capa (encima de las de abajo), en
  `draw` y en los tres trozos del caché. Antes iba toda debajo de todas las capas y un fondo pintado la tapaba.

## Temas de la interfaz
- `Theme.apply` pone los colores en las variables de `Ui` y `MotionActivity.useTheme` arma de nuevo la pantalla sin tocar
  el documento (`StageView.takeFrom` pasa a la mesa nueva la vista, lo elegido y la pluma a medias).
- Color nuevo de la interfaz: una variable en `Ui` con su valor en los tres bloques de `Theme`. No escribir `0x…` a mano
  ni copiar `Ui.X` a una constante. `FILL`/`GREEN` = fondo con letra blanca; `LINK`/`ORANGE` = letra o línea sobre panel;
  sobre `WORK` va siempre letra blanca. Lo que se dibuja sobre el escenario usa `BLUE`, `RED` y `MARK`, iguales en todos.
- Diálogos: `new AlertDialog.Builder(ctx, Theme.dialog())`, nunca un estilo fijo de Android.
- Android: estilos `TemaFormal`, `TemaOscuro`, `Dialogo…` en `styles.xml`. PC: los controles y diálogos leen
  `android.content.res.Skin`, que llena `DesktopMain.skin()`; `desktop/src/cl/dualmotion/R.java` nombra los estilos.

## Programa para Windows (`desktop/`)
- El mismo código de Android corre en el PC **sin cambios**: `desktop/src/android/**` reimplementa en Java2D/Swing las
  clases de Android que usa la app (graphics, view, widget, app, content, os, media…) y `desktop/src/org/json` trae
  org.json. Lista de archivos compartidos en `desktop/build.sh` (`SHARED`); si un archivo nuevo de la app se usa en
  la pantalla, agrégalo ahí. Si usas una API de Android nueva, agrégala al shim (misma firma) o el job `windows` falla.
- Propios del PC (misma API que los de Android): `LinkService`, `Updater` e `Installer` (se actualiza solo, ver abajo),
  `Export` (ffmpeg: frames BGRA por tubería → libx264 + AAC), `DesktopMain`, `Icon`.
- `MotionActivity.desk = true` en el PC: papel SOLO, paneles más angostos, atajos de teclado (`shortcut()`:
  Ctrl+Z/Y/S/O/X/C/V, F5/F6/F7, Supr, letras de herramientas). Mouse: izquierdo = dedo, rueda = zoom,
  botón medio / Alt / arrastre derecho = mover con dos dedos, clic derecho = mantener presionado (en la mesa, menú
  Cortar / Copiar / Pegar: `performContextClick`).
- Audio con `ffmpeg.exe` (va dentro del zip): decodificar (MediaExtractor/MediaCodec), grabar voz (WAV → m4a) y MP4.
- Datos en `%APPDATA%\DUAL Motion`; videos en Videos › DUAL Motion; PNG en Imágenes › DUAL Motion.
- CI: job `windows` (windows-latest, JDK 21) → `desktop/empaquetar.sh` (jpackage app-image) + ffmpeg → `DualMotion-Windows.zip` en el mismo release.
- Prueba local en Linux: compilar como `desktop/build.sh` y correr `java -Ddm.scale=1.0 -cp … cl.dualmotion.DesktopMain` bajo Xvfb.

### Teléfono como mesa del PC (opcional)
- Papel nuevo `MESA = "mesa"` en el teléfono ("Mesa del PC" al elegir papel). El PC (desk + SOLO) es dueño del
  documento; se eligen y se aceptan como cualquier pareja (ver "Vinculación").
- PC → teléfono: `moFull` al conectar y al cambiar de escena (`deskSync()`), `mo` tras cada `submit`, `moState` en
  `stateChanged`, imágenes y sonidos a pedido (`moImgReq`/`moSndReq`).
- Teléfono → PC: todo `submit()` de la mesa se manda como `moReq` (no se aplica local; vuelve como `mo`), y
  `moText`/`moEnter`/`moExit`/`moSel`/`moPick`/`moCmd playHere` igual que el extendido. El texto se escribe en el PC.
- La mesa del PC no guarda autosave ni estado propio; su menú tiene enviar un proyecto, conexión, tema,
  buscar actualización (solo este teléfono: el PC se actualiza desde su propio ☰), cambiar papel y cerrar.

## Capas: arrastrar para ordenar y doble toque para renombrar
- `TimelineView`: arrastrar el **nombre** de una capa (no sus íconos ojo/candado/contorno) la cambia de lugar
  (`layerDragL/To`, línea naranja donde queda, autodesplazamiento en los bordes) → `Host.moveLayer` → op `layerMove`.
  La lista de nombres ya no se desplaza arrastrando; se desplaza desde la grilla.
- Doble toque en el nombre (< 400 ms, misma capa) → `Host.renameLayer` → `rename()`.

## Grosores predeterminados
- Debajo de la barra de Grosor hay 4 botones (por defecto 2, 4, 8, 15; prefs `widthPresets`). Tocar = usar;
  mantener presionado (clic derecho en el PC) = cambiar su valor (`editWidthPreset`). El que coincide se ve verde.
- El ☰ del panel de propiedades solo aparece con dos teléfonos (en un solo teléfono está el ☰ de la mesa). El PC no tiene
  ☰: tiene la barra de menús (`Menus`, ver "PC: barra de menús").
- Shim de escritorio: `AlertDialog` cierra primero y después llama al listener (si la opción abría otro diálogo,
  ese quedaba como hijo del que se cerraba y desaparecía: "Renombrar" no hacía nada). Enter en un `EditText` de una
  línea dispara el botón de aceptar.

## Mano alzada lisa (`Trazo`, compartido; solo geometría)
- `Trazo.prepare/steady`: puntos parejos por una curva que pasa por todos (un trazo rápido trae pocos), promedio
  gaussiano que no encoge y esquinas respetadas (`corners`: el giro está en un punto). Alcance `StageView.steadyR`:
  9 dp el pincel, 5 dp el lápiz. `Trazo.fit` lo pasa a pocas curvas Bézier (Schneider).
- El pincel y el borrador pasan por una máscara de píxeles y vuelven a vector (`Brush.vectorize`): el borde es una
  escalera y `Trazo.outline` lo deja liso, sin tocar las esquinas de verdad. La máscara del pincel va a ≥ 2 px por unidad.
- Lápiz, dos opciones en el panel (`State.penJoin`, `penStyle`; apagadas de fábrica), `StageView.finishPencil`:
  - **Unir puntos cercanos**: si el comienzo y el final quedan a `joinR()` (14 dp + grosor) se cierra la línea, sin
    relleno; si una punta queda cerca de la punta libre de otra línea del mismo color y grosor, pasan a ser una
    (orden `replace`, un solo ↶); con otro color o grosor solo se tocan. Un círculo azul muestra dónde se va a unir.
  - **Estilizar figuras** (`Trazo.stylize`): círculo, óvalo, rectángulo, cuadrado, triángulo y tramos rectos; queda
    un 15 % de lo dibujado (`KEEP`). Lo que no reconoce queda como se dibujó.
- Mayús al dibujar (`StageView.even`): Óvalo y Rectángulo del mismo ancho que alto (según lo que se ve, aunque el
  clave esté estirado) y Línea cada 45°.
- Prueba: paso `dibujo` de `desktop/test/run.sh` (deja fotos en `desktop/build/test`).

## Espacio = mano; tocar el punto del clave selecciona su contenido
- Mantener presionado el espacio activa la Mano; al soltarlo vuelve la herramienta anterior (`spaceTool`).
  Con la vista previa abierta, el espacio sigue pausando. Enter reproduce.
- Tocar un fotograma clave en la línea de tiempo → `Host.keyTapped` → con Selección, Subselección o Transformación
  libre, `cmd("selAll")` → `StageView.selectAll()`; Supr / Retroceso borra la selección. Con cualquier otra herramienta
  solo cambia de capa y fotograma: **elegir capas o fotogramas nunca cambia la herramienta** ni elige el contenido.
  Edición › Seleccionar todo (`selectAll`) sí pasa a la flecha.

## Pincel: dibujo combinado (los rellenos que se tocan quedan unidos)
- `Brush.paint` (todos los modos menos "Pintar dentro"): los rellenos simples del MISMO color (sin línea, sin
  efectos, no objetos) que el trazo toca o encima (`grow` = 1 px) se unen con él en una sola forma. Va en un solo
  paso con la op `fillArea` (`rm` = las formas que se quitan, `at` ya contado sin ellas) → un solo ↶.
- La forma unida queda arriba (como el trazo nuevo). Otros colores no se tocan ni se cortan.
- Flechas del teclado con algo seleccionado (`selN > 0`): `cmd("nudge:dx:dy")` → `StageView.nudge` (op `set`).
  1 punto por toque, 10 con Mayús; mantenerla repite. En dos teléfonos viaja como `moCmd` al extendido.

## Enviar al PC / sincronizar (PcSync.java, compartido)
- Teléfono: ☰ › "Enviar al PC / sincronizar…" (no en el extendido ni en la mesa del PC). Abre SU PROPIA conexión
  `Net` de cliente (aparte de LinkService, papel `envio`; va al último PC usado o pregunta a cuál con `Vincular`) y la cierra al terminar.
- Sin unir: elegir "Como copia aparte" (con nombre) o "Mantenerlo en los dos y sincronizarlos". Si el proyecto no
  tenía archivo y se sincroniza, se guarda en `LinkService.projectsDir` (teléfono: archivos de la app › Proyectos).
- Cada lado guarda, por proyecto unido, la huella del CONTENIDO de su archivo en la última sincronización
  (`Files.contentHash`: cada parte del zip por nombre y bytes, sin fechas). Así cada lado sabe si cambió.
  Teléfono: prefs "pcLinks" {docUri: {pid, h}}. PC: prefs "pcLinks" {pid: {path, h, name}}.
- Mensajes: moPrjHi → moPrjSt → (si hay diferencias el teléfono pregunta cuál queda) moPrjGo dir up|down|none →
  moPrjF (trozos, `PcSync.sendFile` / `FileXfer.receive`) → moPrjOk.
- PC: guarda en Documentos › DUAL Motion (`-Ddm.projects=` para pruebas) y lo abre. Antes de abrir otro, lo que
  tenía abierto queda guardado (en su archivo, o como "Sin guardar fecha.dmo"). Un teléfono que viene a mandar
  (`syncPeer`) no se toma como mesa (no recibe moFull ni avisos de mesa).
- Prueba en un solo PC: dos programas, uno con `-Ddm.phone=true` (hace de teléfono) y prefs pcIp=127.0.0.1.
  Es lo que hace `desktop/test/cl/dualmotion/Enviar.java` (al final de `run.sh`).
- Si el archivo del proyecto abierto no se puede leer o escribir (se movió, se borró, sin permiso, cortado), `Phone.rescue`
  escribe lo abierto en un archivo nuevo (`docUri` cambia, sigue unido al mismo `pid`) y lo manda; el que falla no se toca.
  Con un archivo elegido de la memoria no hay de dónde rescatar: se muestra el motivo (`Files.lastError`).

## Tabletas digitalizadoras y presión
- Pincel con presión: cada punto lleva {x, y, presión}; presión = -1 con dedo o mouse (ancho parejo).
  `Brush.pressureMask` dibuja cada tramo con `widthAt(ancho, presión)` (15 % a 100 %), presión suavizada
  (`pressures`). La vista previa mientras se pinta también (`StageView.drawPressurePreview`).
- Goma del lápiz (TOOL_TYPE_ERASER): borrador mientras dura el trazo (`Host.penEraser`), luego vuelve la herramienta.
- Android: los lápices (S-Pen, USB) ya dan TOOL_TYPE_STYLUS y getPressure.
- Windows: `desktop/.../Tablet.java` lee WinTab (wintab32.dll del driver: Wacom, Huion, XP-Pen, Gaomon…) con la
  API de funciones nativas de Java 21 (preview: build con `--release 21 --enable-preview`, jpackage con
  `--enable-preview --enable-native-access=ALL-UNNAMED`). Contexto del sistema sin mensajes: el lápiz sigue
  moviendo el cursor; se leen los paquetes (status, cursor, buttons, pressure) cada 4 ms → `android.view.Pen`, y
  `View.touch` arma el MotionEvent con esa presión y tipo. Goma = TPS_INVERT. Sin WinTab: el lápiz es un mouse.
  Con `invokeExact` hay que recibir siempre el resultado con su tipo (`int x = (int) h.invokeExact(…)`): como instrucción
  suelta compila, pero lanza WrongMethodTypeException al correr (así estuvo sin presión hasta ene. 2027).
  Se arranca por reflexión desde DesktopMain (si falla, nada se rompe).

## PC: vista previa sin franjas (tearing)
- En Windows, con Direct3D y la ventana a pantalla completa, la vista previa se veía en franjas de cuadros distintos
  (se mostraba a medio refrescar). DesktopMain y jpackage usan `-Dsun.java2d.d3d=false -Dsun.java2d.noddraw=true`:
  la imagen va por GDI y el compositor de Windows la muestra sincronizada. El MP4 nunca tuvo el problema.
- La vista previa de la película usa `mFrameMs` (la hora tomada en cada cuadro del reloj), no `movieMs()` en cada
  dibujo: todo lo que se pinta en un mismo cuadro muestra el mismo fotograma.

## Abrir .dmo: motivo visible, sin leer a medias
- `Files.read` toma el mismo candado que `zip` (Files.class): si el archivo se está guardando, espera y no lo lee
  a medias. Reintenta 3 veces (400 ms; en Windows un archivo recién escrito puede quedar tomado un momento).
- Si falla, `Files.lastError` guarda el motivo (excepción y primeras líneas) y `Files.openFailed` lo muestra con
  "Copiar detalle". Antes todo salía como "no es un archivo de DUAL Motion (o es demasiado grande)".

## Guardar .dmo sin archivos cortados
- Causa del "Unexpected end of ZLIB input stream": en el PC, al cerrar, `finish()` → onStop → `saveFileNow(true)`
  arranca el guardado en otro hilo y `onFinished` hacía `System.exit(0)` al tiro: el .dmo quedaba a medias.
- Ahora los guardados pasan por `Files.writer` (cuenta los que están en curso) y DesktopMain espera
  `Files.awaitWrites(30000)` antes de salir.
- Archivos comunes (Uri "file": el PC y los proyectos en carpetas de la app) se escriben en `nombre.dmo.guardando`
  y al final reemplazan al de verdad (`Files.replace`: NIO atómico → NIO → renameTo). Si se corta, queda el anterior.
- Archivos del selector de Android (content:) no se pueden reemplazar de una: abrirlos para escribir ya los vacía, y si
  Android cerraba la app ahí (al actualizarla) el .dmo quedaba cortado. `Files.deliver`: primero una copia entera en
  `files/guardando/`, después se pasa. Si se corta, `Files.finishSaves` lo termina al abrir la app (o deja la copia en
  Recuperar trabajo). No escribir nunca un .dmo directo a un content:. Prueba: paso `cortes`.

## Nada se pierde; Esc no cierra; traer un proyecto del teléfono desde el PC
- PC: Esc ya no cierra el programa (`onBackPressed` con `desk`: cierra vista previa/escenas o quita la selección).
- `Files.backupNow` (en `loadOpened` y en "Nuevo documento"): antes de reemplazar lo abierto, si tiene algo, una
  copia completa en `files/Recuperados/` ("fecha - nombre.dmo", quedan 40). Se escribe en el mismo hilo (lo que
  sigue borra las escenas). ☰ › "Recuperar trabajo sin guardar…" (`Files.recoverDialog`) las lista y abre la
  elegida como trabajo sin guardar ("nombre (recuperado)").
- PC: ☰ › "Traer un proyecto del teléfono…" manda `moPickPrj` a la mesa; la mesa abre su selector de archivos
  (`Files.pickProject`, REQ_PROJECT) y `PcSync.Phone(a, uri)` lo manda por la MISMA conexión (`viaLink`,
  moPrjHi con mesa:true: el PC no la toma como syncPeer y sigue siendo mesa). En la mesa también:
  ☰ › "Enviar un proyecto al PC…". Si gana la versión del PC, se reescribe el archivo del teléfono (no se abre).
- `MDoc.load` sube `version`: si no, la mesa seguía mostrando la imagen guardada (vieja) de las capas al
  recibir moFull (se veía en blanco al conectar).

## Nintendo Switch (homebrew nativo, `switch/`)
- App nativa en C++17 con devkitPro + libnx → `DualMotion.nro` (job `switch` del workflow, imagen
  `devkitpro/devkita64`; se sube al mismo release). Se pone en `/switch/` de la microSD y se abre desde hbmenu.
- No es Java: es un port. Mantener el MISMO formato .dmo y las mismas reglas que MDoc.java:
  - `source/core/json.*`: JSON propio (claves en orden, números como Java, colores ARGB como int con signo).
  - `source/core/doc.*`: Shape/Key/Layer/Symbol/Doc, `pose()` (interpolación con ease y spin, igual que
    MDoc.pose/lerpShape), órdenes key (F6/F7), frame (F5), delFrame, addShape, removeShapes, add/delLayer, editAt.
  - `source/core/dmo.*`: zip con miniz. Solo se reescribe documento.json; pelicula.json, escenas/, imagenes/ y
    sonidos/ se copian tal cual (`Project.parts`). Guardar es todo o nada (`.guardando` y renombrar).
  - `source/core/render.*`: dibujo con PlutoVG (vectorial con suavizado): poses, formas, símbolos con su línea de
    tiempo, imágenes, texto (letra del sistema), papel cebolla. Efectos (resplandor/sombra) todavía no.
  - `source/core/tools.*`: lápiz (`smooth` = Render.smooth), pincel (`brushShape`: forma cerrada rellena, sin línea,
    como el pincel del teléfono) y `hitShape` (borrador de formas enteras).
- `source/app.*`: toda la interfaz (1280×720) sin depender de la consola: barra de arriba, línea de tiempo, herramientas
  (Lápiz, Pincel, Borrar, Mano, colores, grosor), botones de clave/fotograma/capa/deshacer/cebolla, menú (guardar,
  abrir, nuevo, recuperar, acerca de, salir), autoguardado (`/switch/DualMotion/autoguardado.dmo` + estado.txt) y
  Recuperados (antes de abrir otro o nuevo). Joy-Con: A reproducir, B deshacer, Y rehacer, X clave, L/R fotograma,
  arriba/abajo capa, ZL/ZR herramienta, − cebolla, + menú, sticks mover/acercar; dos dedos: acercar y mover.
- `source/main.cpp`: solo la consola (framebuffer RGBA, táctil, Joy-Con, letra compartida `pl`, teclado `swkbd` solo
  como juego —desde el álbum se usa un nombre con fecha—, microSD).
- Probar en Linux sin consola: `switch/test/build.sh` → `/tmp/swb/core_test in.dmo out.png out.dmo [f] [letra.ttf]`
  (abre, dibuja y guarda) y `/tmp/swb/app_test` (maneja la interfaz con toques simulados y guarda capturas en /tmp/swapp).
- Bibliotecas en `switch/lib/` (MIT): PlutoVG 1.3.3 y miniz (con `miniz_export.h` propio).
- Etapas siguientes: selección/mover, transformación libre, interpolación desde la Switch, símbolos (crear/editar),
  texto, sonido, exportar video, rueda de color.

## PC: barra de notificaciones, cerrar y copia automática (ene. 2027)
- **Reemplazar archivos: siempre `Files.replace(tmp, destino)`, nunca `File.renameTo`** (en Windows puede fallar sin
  aviso si el destino existe). Si la foto de recuperación no se pudo escribir, `snapshot` NO borra los diarios.
  `adoptPendingSnapshots` (al abrir) toma las fotos `.json.tmp` enteras y más nuevas que dejaron versiones anteriores.
- En el PC la foto sale sola 5 s después de dibujar (60 s si tarda más de 300 ms en escribirse). Al abrir un archivo la
  foto es inmediata: el diario nuevo no se mezcla con el del documento anterior.
- `Notice` (compartido): qué está haciendo la app, desde cualquier hilo: `begin(clave, texto)` / `end(clave, listo)`,
  `flash` (aviso corto), `problem(clave, texto|null)`. `Notice.Bar` es la barra de la fila de arriba, solo con `desk`
  (ahí no hay `connLabel`): a la derecha, cuadrito verde con el nombre del aparato dual, que llega en `moHi {name}`
  (mesa) o en `dev` de `moPrjHi`. El estado es estático: la pantalla se puede rearmar. Un trabajo lento nuevo debe
  avisar con `begin`/`end`; si cerrar lo cortaría, agregar su clave en `Notice.running`.
- Cerrar (X de la ventana → `requestClose`, o `askQuit`): si falta guardar (`unsaved()`), Guardar / No guardar /
  Cancelar. "Guardar" cierra recién cuando el archivo quedó escrito (`quitAfterSave` → `saveFinished`). `DesktopMain`
  espera el disco, los .dmo y las preferencias. `fileDirty` se recuerda en prefs.
- Un error suelto en el PC ya no cierra el programa (`Crash`): se anota, se avisa en la barra y se sigue.
- `Single`: un solo programa abierto por carpeta de datos (dos se pisaban la copia). El segundo le pasa su archivo al
  primero. Para pruebas con dos en un PC: distinta `APPDATA` o `-Ddm.multi=true`.
- Transformación libre + Mayús al escalar (esquina o lado): mismo factor a lo ancho y a lo alto (`StageView.scaleEven`).
  Mayús llega en cada toque (`getMetaState`) y por teclado (`shiftKey`): apretarla o soltarla a mitad del gesto se nota.
- Transformación libre + Supr borra lo elegido (`StageView.deleteSelection`).
- Supr / Retroceso / ✕ con un trozo de sonido elegido en la línea de tiempo borra ese trozo (`deleteClip`, antes que lo de
  la mesa). Pasar a otra capa lo deja de elegir; arrastrarlo deja su capa como la actual. Prueba: paso `sonido`.
- Prueba: `desktop/build.sh` y `desktop/test/run.sh` (en Linux con `xvfb-run`); corre también en Windows en cada pull
  request (`.github/workflows/prueba-pc.yml`).
- Teclas F (`MotionActivity.frameOp`): el teclado, los botones y el menú Insertar pasan por ahí y hacen lo mismo. F6 / F7
  sobre un clave (o con el botón en "→") van al fotograma siguiente y avanza el cabezal; Mayús+F6 / Mayús+F7 quitan el clave.
  Si no se puede, sale un aviso: una tecla nunca se queda callada. Con un menú abierto lo cierran y actúan (`Activity`).
  Prueba: paso `teclas`, con teclas de verdad (`Robot`).
- Cuadros de selección (`StageView.drawSelection`): el punteado y el que se arrastra van en coordenadas de la escena
  (`toScene`, `Render.boundsIn`), no en las del clave: quedan derechos aunque el clave esté girado. Solo el cuadro de
  Transformación libre gira con la figura.

## PC: se actualiza solo (ene. 2027)
- `Updater.check` / `checkQuiet` (al abrir, cada 3 h): la versión más nueva que YA trae `DualMotion-Windows.zip`. Lo baja
  con el programa en uso (avance en `Notice`), revisa tamaño, sha256 y versión, y lo deja en `.actualizacion/nueva`, dentro
  de la carpeta del programa. "Reiniciar ahora" (`MotionActivity.reopen`) o, si no, al cerrar: `DesktopMain` llama
  `Updater.onExit` con todo ya guardado.
- `Installer`: lo corre la versión NUEVA (`nueva/DUAL Motion.exe --instalar carpeta pid reabrir`), porque Windows no deja
  cambiar un programa abierto. Cambia las carpetas con renombres y lo deshace todo si algo falla. **Esos argumentos los
  manda la versión anterior: no cambiarlos**, ni el nombre del .exe, ni la carpeta dentro del zip.
- Solo toca lo que trae el zip; lo que la persona guardó en la carpeta queda. Sin permiso de escritura ofrece el zip a mano.
- Prueba completa: `desktop/test/actualizar.sh` (solo Windows, en cada pull request). `-Ddm.updates=URL` cambia el servidor.

## PC: barra de menús, avance de la descarga y panel ordenado (ene. 2027)
- `desktop/src/cl/dualmotion/Menus.java`: Archivo, Edición, Insertar, Ver, Reproducir, Teléfono y Ayuda, bajo la barra de
  notificaciones (`MotionActivity.deskMenu`, lo pone `DesktopMain`). Reemplaza al ☰, que en el PC no existe. Una opción
  nueva del PC va ahí; si también es de los teléfonos, además en `MotionActivity.menu()`. En los textos que dicen dónde está
  algo, usar `MotionActivity.where(menú, opción)`. Con un menú abierto, el teclado es del menú (`Activity`).
- `Notice.progress(texto, 0..1, alTocar)`: avance de la versión nueva, pintado en la barra del naranja al verde
  (`Bar.loadColor`); en 1 queda verde hasta que se instala y tocarla ofrece reiniciar.
- La versión va al pie de las herramientas (`buildTools`, solo PC).
- Acerca de (`about`, PC y teléfonos): qué es, "Creado por Edoloco el 31 de octubre de 2026" (fecha de la etapa 1),
  actualización con su fecha (`versionDate`, sale del número) y el estado del lápiz (`dm.tablet`) o el papel del teléfono.
- Panel de propiedades: `divider(col)` separa las secciones. Efectos: cada uno con + / − (`fxSection`, prefs `fxGlowOpen` y
  `fxShadOpen`) y deslizadores (`FxRow`), que aplican al soltar (un solo ↶) y prenden el efecto si estaba apagado. Sobre
  ellos la rueda del mouse desplaza el panel, no cambia el valor.
- Prueba: paso `interfaz` de `desktop/test/run.sh` (deja fotos en `desktop/build/test`).

## Cortar, copiar, pegar y transformar solo lo elegido (ene. 2027)
- `MotionActivity.editCut / editCopy / editPaste`: lo mismo para el teclado, el botón derecho (`contextMenu`) y los menús.
  La selección vive en la mesa: van por `cmd("cutSel" / "copySel" / "pasteSel")`.
- Un solo portapapeles (`clip`): formas `{shapes}` en coordenadas de la **escena** (caen en su mismo lugar aunque el clave de
  destino tenga otra pose) o fotogramas `{n, keys}`. Sin nada elegido, o si el fotograma se eligió por su punto
  (`StageView.selFrame`), se copia el fotograma con su interpolación, como siempre. Pegar: orden `addAll {l,f,ss}`, un solo ↶.
- Transformación libre (`StageView.freeBox`): con una **parte** del clave elegida cambia esas formas (orden `set`); con
  **todo** elegido (el punto del fotograma) cambia el clave (`xf`), que es lo que se interpola. Sin nada elegido no hay cuadro.
- `Shape.m` {a,b,c,d}: giro y escala propios de un objeto (símbolo, imagen, texto) alrededor de n[0], n[1]; en el JSON, "m".
  Las formas dibujadas no lo usan (se mueven sus nodos). Todo pasa por `Shape.transform` y `Render.objMatrix`;
  `Render.bounds` ya lo cuenta, `rawBounds` no. Una versión anterior de la app lo ignora: dibuja el objeto sin girar.
- `validateSel`: si al editar en medio de una interpolación se crea ahí el clave, lo elegido sigue elegido.

## PC: elegir varios fotogramas (ene. 2027)
- `TimelineView.range`: con el mouse, arrastrar sobre las capas elige fotogramas (de una o varias capas) y Mayús + clic extiende.
  Solo un clave elegido antes con un clic (`pickL`, `pickF`) se mueve al arrastrarlo. Lo elegido se suelta con un clic, al
  cambiar el documento o al elegir algo en la mesa. Solo en el PC (`desk`): en los teléfonos el dedo sigue desplazando.
- Desplazar la grilla en el PC: rueda (con Mayús, siempre fotogramas), botón del medio, Alt + arrastrar o arrastrar bajo las capas.
- Botón derecho (`performContextClick` → `MotionActivity.framesMenu`): menú de los fotogramas elegidos o del que está bajo el mouse.
  En el teléfono sigue `frameMenu` (mantener presionado). Una vista del PC con menú propio solo redefine `performContextClick`.
- Con fotogramas elegidos, Ctrl+C / X / V, Supr y Mayús+F5 son para ellos (`copyRange`, `rangeOp`). Varias capas se copian como
  `{n, rows:[{n, keys}]}`. Órdenes: `pasteRows {l,f,n,rows}`, `clearFrames` y `delFrames {l,l2,f,n}`: un solo ↶, saltan las capas
  de sonido y las bloqueadas, y lo que se veía antes y después del tramo no cambia.
- Prueba: paso `fotogramas` de `Recuperar`.

## PC: sin límite de fotogramas (ene. 2027)
- `TimelineView.clampScroll`: en los teléfonos la línea de tiempo llega hasta 60 fotogramas después del último; en el PC
  (`MotionActivity.desk`) no tiene tope. Con el cabezal o un clave arrastrado al borde derecho sigue avanzando sola
  (`onEdge`). Un GIF entra con todos sus cuadros en el PC (`Images.importGif`). Prueba: paso `largo` de `Recuperar`.
