package com.bingo.tarjetones

import android.app.Application
import android.content.Context
import android.net.nsd.*
import android.os.*
import android.media.*
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import okhttp3.*
import org.json.*
import java.util.UUID
import java.util.concurrent.TimeUnit

data class Mesa(val nombre: String, val host: String, val puerto: Int, val cupos: String)
data class Carton(val id: String, val n: List<Int>)   // 25 números por filas; centro = 0

val FIGURAS: Map<String, List<List<Int>>> = run {
    val filas = (0..4).map { f -> (0..4).map { f * 5 + it } }
    val cols = (0..4).map { c -> (0..4).map { it * 5 + c } }
    val d1 = listOf(0, 6, 12, 18, 24); val d2 = listOf(4, 8, 12, 16, 20)
    mapOf("linea" to filas + cols + listOf(d1, d2),
        "esquinas" to listOf(listOf(0, 4, 20, 24)),
        "L" to listOf((cols[0] + filas[4]).distinct()),
        "X" to listOf((d1 + d2).distinct()),
        "T" to listOf((filas[0] + cols[2]).distinct()),
        "lleno" to listOf((0..24).toList()))
}

fun JSONArray.ints() = List(length()) { getInt(it) }
fun JSONArray.objs() = List(length()) { getJSONObject(it) }
fun carton(o: JSONObject) = Carton(o.getString("id"), o.getJSONArray("numeros").ints())
// La Balotera envía LINEA, ESQUINAS, L, X, T y LLENO
fun clave(f: String) = if (f.length == 1) f else f.lowercase()
fun Carton.json(): JSONObject = JSONObject().put("id", id).put("numeros", JSONArray(n))

class Juego(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("bingo", Context.MODE_PRIVATE)
    private val ui = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder().pingInterval(5, TimeUnit.SECONDS).build()
    private val nsd = app.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var ws: WebSocket? = null
    private var buscador: NsdManager.DiscoveryListener? = null
    private val enviados = mutableSetOf<String>()
    private val equipo = prefs.getString("equipo", null)
        ?: UUID.randomUUID().toString().also { prefs.edit().putString("equipo", it).apply() }

    var mesas by mutableStateOf(listOf<Mesa>())
    var destino by mutableStateOf<Mesa?>(null)
    var nombre by mutableStateOf("")
    var codigo by mutableStateOf("")
    var error by mutableStateOf("")
    var unido by mutableStateOf(false)
    var conectado by mutableStateOf(false)
    var cartones by mutableStateOf(listOf<Carton>())
    var balotas by mutableStateOf(listOf<Int>())
    var figura by mutableStateOf("linea")
    var premio by mutableStateOf("")
    var ronda by mutableStateOf("")
    var enRonda by mutableStateOf(false)
    var ganadores by mutableStateOf<List<Pair<String, Carton>>?>(null)
    var gane by mutableStateOf(false)
    var sonido by mutableStateOf(prefs.getBoolean("sonido", true))

    init { restaurar(); buscar() }

    fun tapado(num: Int) = num == 0 || num in balotas
    fun faltan(c: Carton) = FIGURAS.getValue(figura).minOf { p -> p.count { !tapado(c.n[it]) } }
    fun alternarSonido() { sonido = !sonido; prefs.edit().putBoolean("sonido", sonido).apply() }

    fun buscar() {
        detener(); mesas = emptyList()
        val l = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(s: NsdServiceInfo) = resolver(s, 3)
            override fun onServiceLost(s: NsdServiceInfo) { ui.post { mesas = mesas.filter { it.nombre != s.serviceName } } }
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { ui.post { error = "No se pudo buscar mesas" } }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
        }
        buscador = l
        nsd.discoverServices("_bingo._tcp", NsdManager.PROTOCOL_DNS_SD, l)
    }
    private fun detener() { buscador?.let { runCatching { nsd.stopServiceDiscovery(it) } }; buscador = null }

    @Suppress("DEPRECATION")
    private fun resolver(s: NsdServiceInfo, intentos: Int) {
        nsd.resolveService(s, object : NsdManager.ResolveListener {
            override fun onResolveFailed(i: NsdServiceInfo, e: Int) {
                if (intentos > 0) ui.postDelayed({ resolver(s, intentos - 1) }, 500)
            }
            override fun onServiceResolved(i: NsdServiceInfo) {
                val m = Mesa(i.serviceName, i.host?.hostAddress ?: return, i.port,
                    i.attributes["cupos"]?.let { String(it) } ?: "?")
                ui.post { mesas = mesas.filter { it.nombre != m.nombre } + m }
            }
        })
    }

    fun conectar() {
        val m = destino ?: return
        ui.removeCallbacksAndMessages(null)
        ws?.cancel(); error = ""
        val host = if (':' in m.host) "[${m.host}]" else m.host
        val peticion = runCatching { Request.Builder().url("ws://$host:${m.puerto}/bingo").build() }
            .getOrElse { error = "Dirección no válida"; return }
        ws = http.newWebSocket(peticion, object : WebSocketListener() {
            override fun onOpen(w: WebSocket, r: Response) { ui.post {
                if (w === ws) { conectado = true; enviar("unirse", "codigo" to codigo, "nombre" to nombre, "dispositivo" to equipo) }
            } }
            override fun onMessage(w: WebSocket, t: String) { ui.post {
                if (w === ws) runCatching { recibir(JSONObject(t)) }.onFailure { error = "Mensaje no válido de la Balotera" }
            } }
            override fun onFailure(w: WebSocket, t: Throwable, r: Response?) { ui.post { caida(w); if (w === ws) error += "\n${m.host}:${m.puerto}\n${t.message}" } }
            override fun onClosing(w: WebSocket, c: Int, r: String) { w.close(1000, null); ui.post { caida(w) } }
        })
    }
    private fun caida(w: WebSocket) {
        if (w !== ws) return
        conectado = false
        error = if (unido) "Sin conexión. Reintentando…" else "No hay conexión con la mesa"
        if (unido) ui.postDelayed({ conectar() }, 2000)
    }
    private fun enviar(tipo: String, vararg datos: Pair<String, Any>) {
        val o = JSONObject().put("tipo", tipo)
        datos.forEach { o.put(it.first, it.second) }
        ws?.send(o.toString())
    }
    fun elegir(cantidad: Int) = enviar("elegir_tarjetas", "cantidad" to cantidad)

    private fun recibir(o: JSONObject) {
        when (o.getString("tipo")) {
            "aceptado" -> { unido = true; error = ""; enviados.clear(); detener() }
            "rechazado" -> {
                val motivo = o.optString("motivo", "La Balotera rechazó la conexión")
                if (motivo == "La figura aún no está completa") error = motivo
                else { salir(); error = motivo; return }
            }
            "tarjetas" -> {
                val a = o.getJSONArray("cartones")
                cartones = List(a.length()) { Carton("c$it", a.getJSONArray(it).ints()) }.take(3)
            }
            "ronda_iniciada" -> {
                error = ""; figura = clave(o.getString("figura")); premio = o.optString("premio"); ronda = o.getString("ronda")
                balotas = emptyList(); ganadores = null; gane = false; enviados.clear()
                enRonda = cartones.isNotEmpty()
            }
            "balota" -> { val n = o.getInt("numero"); if (n !in balotas) { balotas = balotas + n; avisar(false) } }
            "estado" -> {
                val actual = o.getString("ronda")
                // Si ya estaba en la mesa y se perdió el inicio, participa; si entra tarde, espera
                enRonda = o.getBoolean("enRonda") && cartones.isNotEmpty() && ronda != "" && (actual != ronda || enRonda)
                ronda = actual; figura = clave(o.getString("figura")); premio = o.optString("premio")
                balotas = o.getJSONArray("balotas").ints()
            }
            "ganador" -> {
                val lista = o.getJSONArray("ganadores").objs()
                val ganadoras = lista.map { it.getString("nombre") to Carton("g", it.getJSONArray("carton").ints()) }
                // Los cartones son únicos en la mesa: si el ganador es uno de los míos, gané
                gane = ganadoras.any { g -> cartones.any { it.n == g.second.n } }
                ganadores = ganadoras
                premio = o.optString("premio", premio); enRonda = false
                if (gane) avisar(true)
            }
            "ronda_anulada" -> { enRonda = false; balotas = emptyList(); error = "Ronda anulada" }
            "mesa_cerrada" -> { salir(); error = "La mesa se cerró"; return }
        }
        if (enRonda) cartones.filter { faltan(it) == 0 && enviados.add(it.id) }
            .forEach { enviar("bingo", "carton" to JSONArray(it.n)) }
        guardar()
    }

    private fun avisar(victoria: Boolean) {
        if (!sonido) return
        val tono = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
        tono.startTone(if (victoria) ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD else ToneGenerator.TONE_PROP_BEEP, if (victoria) 1500 else 120)
        ui.postDelayed({ tono.release() }, 1800)
        @Suppress("DEPRECATION")
        (getApplication<Application>().getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            .vibrate(VibrationEffect.createOneShot(if (victoria) 800L else 60L, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun guardar() {
        val m = destino ?: return
        if (!unido) return
        prefs.edit().putString("sesion", JSONObject().put("mesa", m.nombre).put("host", m.host).put("puerto", m.puerto)
            .put("nombre", nombre).put("codigo", codigo).put("figura", figura).put("premio", premio)
            .put("ronda", ronda).put("enRonda", enRonda).put("balotas", JSONArray(balotas))
            .put("cartones", JSONArray(cartones.map { it.json() })).toString()).apply()
    }
    private fun restaurar() {
        val o = JSONObject(prefs.getString("sesion", null) ?: return)
        destino = Mesa(o.getString("mesa"), o.getString("host"), o.getInt("puerto"), "?")
        nombre = o.getString("nombre"); codigo = o.getString("codigo"); figura = o.getString("figura")
        premio = o.getString("premio"); ronda = o.getString("ronda"); enRonda = o.getBoolean("enRonda")
        balotas = o.getJSONArray("balotas").ints()
        cartones = o.getJSONArray("cartones").objs().map(::carton)
        unido = true; conectar()
    }
    fun salir() {
        ui.removeCallbacksAndMessages(null)
        ws?.close(1000, "salir"); ws = null
        prefs.edit().remove("sesion").apply()
        destino = null; codigo = ""; error = ""; unido = false; conectado = false
        cartones = emptyList(); balotas = emptyList(); ganadores = null; enRonda = false; ronda = ""
        buscar()
    }
    override fun onCleared() { ui.removeCallbacksAndMessages(null); ws?.cancel(); detener() }
}
