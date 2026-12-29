package com.bingo.tarjetones

import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*

val Noche = Color(0xFF14163A); val Dorado = Color(0xFFFFC93C)
val Coral = Color(0xFFFF5D73); val Crema = Color(0xFFFFF4D6)

class MainActivity : ComponentActivity() {
    private val juego: Juego by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(darkColorScheme(primary = Dorado, onPrimary = Noche, background = Noche, onBackground = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = Noche) { App(juego) }
            }
        }
    }
}

fun letra(n: Int) = "BINGO"[(n - 1) / 15].toString()

@Composable fun Boton(texto: String, m: Modifier = Modifier, activo: Boolean = true, al: () -> Unit) =
    Button(al, m.heightIn(min = 52.dp), enabled = activo) { Text(texto, fontSize = 18.sp) }
@Composable fun Titulo(t: String) = Text(t, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Dorado)

@Composable fun App(j: Juego) {
    var ayuda by remember { mutableStateOf(false) }
    var saliendo by remember { mutableStateOf(false) }
    var cambiar by remember(j.ronda, j.cartones) { mutableStateOf(false) }
    var visto by remember(j.ganadores) { mutableStateOf(false) }
    val vista = LocalView.current
    DisposableEffect(j.unido) { vista.keepScreenOn = j.unido; onDispose { vista.keepScreenOn = false } }
    BackHandler(ayuda || j.destino != null) { if (ayuda) ayuda = false else if (j.unido) saliendo = true else j.salir() }

    Column(Modifier.safeDrawingPadding().padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Boton(if (ayuda) "Volver" else "¿Cómo se juega?") { ayuda = !ayuda }
            Boton(if (j.sonido) "🔊" else "🔇") { j.alternarSonido() }
            if (j.unido) Boton("Salir") { saliendo = true }
        }
        if (j.error.isNotEmpty()) Text(j.error, color = Coral, fontSize = 18.sp)
        when {
            ayuda -> Ayuda()
            j.destino == null -> Mesas(j)
            !j.unido -> Codigo(j)
            j.ganadores != null && !visto -> Ganador(j) { visto = true }
            !j.enRonda && (j.cartones.isEmpty() || cambiar) -> {
                Titulo("¿Cuántas tarjetas?")
                listOf(2, 3, 1).forEach { n ->
                    Boton("${"🎟️".repeat(n)}  $n" + if (n == 1) " (principiante)" else " tarjetas",
                        Modifier.fillMaxWidth().height(80.dp), j.conectado) { j.elegir(n); cambiar = false }
                }
            }
            !j.enRonda -> {
                Titulo("Sala de espera")
                Text(if (j.conectado) "Conectado a ${j.destino?.nombre}" else "Reconectando…")
                Text("La próxima ronda empezará pronto")
                Boton("Cambiar cantidad de tarjetas") { cambiar = true }
            }
            else -> Partida(j)
        }
    }
    if (saliendo) AlertDialog(onDismissRequest = { saliendo = false }, title = { Text("¿Salir de la mesa?") },
        confirmButton = { Boton("Salir") { saliendo = false; j.salir() } },
        dismissButton = { Boton("Cancelar") { saliendo = false } })
}

@Composable fun Mesas(j: Juego) {
    var ip by remember { mutableStateOf("") }
    var puerto by remember { mutableStateOf("") }
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        Titulo("Mesas disponibles")
        if (j.mesas.isEmpty()) Text("Buscando en tu red Wi-Fi…")
        j.mesas.forEach { m -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) {
            Text(m.nombre, fontSize = 22.sp); Text("Cupos: ${m.cupos}")
            Boton("Vincular") { j.error = ""; j.destino = m }
        } } }
        Boton("Actualizar lista") { j.buscar() }
        Text("Conexión manual")
        OutlinedTextField(ip, { ip = it.trim() }, label = { Text("Dirección IP") }, singleLine = true)
        OutlinedTextField(puerto, { puerto = it.filter(Char::isDigit).take(5) }, label = { Text("Puerto") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        Boton("Usar este celular (127.0.0.1)") { ip = "127.0.0.1" }
        val p = puerto.toIntOrNull()
        Boton("Vincular", activo = ip.isNotEmpty() && p != null && p in 1..65535) { j.destino = Mesa(ip, ip, p!!, "?") }
    }
}

@Composable fun Codigo(j: Juego) {
    Titulo("Vincular")
    OutlinedTextField(j.nombre, { j.nombre = it.take(20) }, label = { Text("Tu nombre") }, singleLine = true)
    Text("Código de 6 dígitos")
    BasicTextField(j.codigo, { j.codigo = it.filter(Char::isDigit).take(6) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        decorationBox = { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(6) { i -> Box(Modifier.size(48.dp, 56.dp).background(Crema, RoundedCornerShape(8.dp)), Alignment.Center) {
                Text(j.codigo.getOrNull(i)?.toString() ?: "", color = Noche, fontSize = 26.sp) } }
        } })
    Boton("Entrar", activo = j.codigo.length == 6 && j.nombre.isNotBlank()) { j.conectar() }
    Boton("Volver a las mesas") { j.salir() }
}

@Composable fun Tarjeta(j: Juego, c: Carton) {
    Column(Modifier.widthIn(max = 420.dp).background(Crema, RoundedCornerShape(12.dp)).padding(6.dp)) {
        Row { "BINGO".forEach { Text("$it", Modifier.weight(1f), Coral, 28.sp, fontWeight = FontWeight.Black,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
        c.n.chunked(5).forEach { fila -> Row { fila.forEach { n ->
            val escala by animateFloatAsState(if (j.tapado(n)) 1f else 0f, tween(350), label = "ficha")
            Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp).border(1.dp, Noche), Alignment.Center) {
                Box(Modifier.fillMaxSize(0.85f).scale(escala).background(Coral.copy(alpha = 0.55f), CircleShape))
                Text(if (n == 0) "★" else "$n", color = Noche, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
        } } }
    }
}

@Composable fun Dibujo(figura: String) {
    val celdas = FIGURAS.getValue(figura)[if (figura == "linea") 2 else 0]
    Column { (0..4).forEach { f -> Row { (0..4).forEach { c ->
        Box(Modifier.padding(1.dp).size(9.dp).background(if (f * 5 + c in celdas) Dorado else Color.Gray))
    } } } }
}

@Composable fun ColumnScope.Partida(j: Juego) {
    var i by remember(j.ronda) { mutableIntStateOf(0) }
    val actual = i.coerceIn(0, j.cartones.lastIndex)
    Text(j.balotas.lastOrNull()?.let { "${letra(it)} $it" } ?: "—", fontSize = 56.sp, color = Dorado, fontWeight = FontWeight.Black)
    Text("Últimas: " + j.balotas.takeLast(5).reversed().joinToString("  ") { "${letra(it)}$it" })
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Dibujo(j.figura); Text("Figura: ${j.figura}\nPremio: ${j.premio}")
    }
    Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Tarjeta(j, j.cartones[actual]) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        j.cartones.forEachIndexed { k, c ->
            val f = j.faltan(c)
            Button({ i = k }, Modifier.weight(1f).heightIn(min = 60.dp)
                .border(if (k == actual) 3.dp else 0.dp, if (k == actual) Color.White else Color.Transparent, CircleShape),
                colors = ButtonDefaults.buttonColors(containerColor = if (f == 1 && k != actual) Coral else Dorado)) {
                Text("${k + 1}\nfaltan $f")
            }
        }
    }
}

@Composable fun Ganador(j: Juego, seguir: () -> Unit) {
    val t by rememberInfiniteTransition(label = "c").animateFloat(0f, 1f,
        infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "y")
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            Titulo(if (j.gane) "¡BINGO! Has ganado" else "Ganó: " + j.ganadores.orEmpty().joinToString { it.first })
            Text("Premio: ${j.premio}" + if (j.ganadores.orEmpty().size > 1) " (compartido)" else "", fontSize = 20.sp)
            j.ganadores.orEmpty().forEach { Text(it.first); Tarjeta(j, it.second) }
            Boton("Esperar siguiente ronda", al = seguir)
        }
        if (j.gane) Canvas(Modifier.matchParentSize()) {
            repeat(90) { k -> drawRect(listOf(Dorado, Coral, Crema)[k % 3],
                Offset((k * 137 % 100) / 100f * size.width, ((k * 61 % 100) / 100f + t) % 1f * size.height), Size(14f, 22f)) }
        }
    }
}

@Composable fun Ayuda() {
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        Titulo("¿Cómo se juega?")
        listOf("Conecta tu celular al mismo Wi-Fi o zona Wi-Fi de la Balotera. No necesitas internet.",
            "Elige tu mesa, toca Vincular y escribe el código de 6 dígitos.",
            "Escoge cuántas tarjetas vas a jugar.",
            "Columnas: B (1–15), I (16–30), N (31–45), G (46–60) y O (61–75). El centro es libre.",
            "La Balotera saca un número a la vez, sin repetir. Si lo tienes, la app lo tapa.",
            "Gana quien complete primero la figura. La app avisa y la Balotera lo confirma.",
            "Si varios completan la figura con la misma balota, comparten el premio."
        ).forEachIndexed { i, s -> Text("${i + 1}. $s", fontSize = 18.sp) }
        mapOf("linea" to "Línea (horizontal, vertical o diagonal)", "esquinas" to "Cuatro esquinas", "L" to "Letra L",
            "X" to "Letra X", "T" to "Letra T", "lleno" to "Cartón lleno").forEach { (k, v) ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Dibujo(k); Text(v) }
        }
    }
}
