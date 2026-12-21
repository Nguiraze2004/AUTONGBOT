package com.nguiraze.net

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object InternetSyncManager {
    private const val TAG = "NGUIRAZE_NET_SYNC"
    private const val PREFS = "nguiraze_net_dados"
    const val URL_PADRAO_FIREBASE = "https://autongbot-default-rtdb.firebaseio.com"

    fun obterBaseUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val salva = (prefs.getString("internet_sync_url", "") ?: "").trim().trimEnd('/')
        return if (salva.startsWith("http")) salva else URL_PADRAO_FIREBASE
    }

    fun guardarBaseUrl(context: Context, url: String) {
        val limpa = url.trim().trimEnd('/')
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("internet_sync_url", if (limpa.startsWith("http")) limpa else URL_PADRAO_FIREBASE)
            .apply()
    }

    fun internetAtiva(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean("internet_sync_ativo", true)
    }

    fun enviarPedidoParaCellBInternet(
        context: Context,
        id: String,
        numeroCliente: String,
        megas: Int,
        sim: Int
    ) {
        if (!internetAtiva(context)) return

        val baseUrl = obterBaseUrl(context)
        Thread {
            try {
                val endpoint = "$baseUrl/ngsync_send/$id.json"
                val payload = JSONObject().apply {
                    put("id", id)
                    put("numero", numeroCliente)
                    put("megas", megas)
                    put("sim", sim.coerceIn(1, 2))
                    put("status", "PENDENTE")
                    put("criadoEm", System.currentTimeMillis())
                }
                val (code, _) = executarHttp("PUT", endpoint, payload.toString())
                if (code in 200..299) {
                    val syncPrefs = context.getSharedPreferences("nguiraze_sms_sync", Context.MODE_PRIVATE)
                    syncPrefs.edit()
                        .putInt("net_total_enviados", syncPrefs.getInt("net_total_enviados", 0) + 1)
                        .putLong("ultima_sync_net", System.currentTimeMillis())
                        .apply()
                    Log.i(TAG, "Pedido enviado por Internet para Cell B: $id ($numeroCliente • ${megas}MB)")
                } else {
                    Log.w(TAG, "Falha HTTP $code ao enviar pedido por Internet: $id")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Erro de rede ao enviar pedido para Cell B: ${e.message}")
            }
        }.start()
    }

    fun publicarStatusExecucaoInternet(
        context: Context,
        id: String,
        numero: String,
        megas: Int,
        codigoStatus: String
    ) {
        if (!internetAtiva(context) || id.isBlank()) return

        val baseUrl = obterBaseUrl(context)
        Thread {
            try {
                val endpoint = "$baseUrl/ngsync_status/$id.json"
                val payload = JSONObject().apply {
                    put("id", id)
                    put("numero", numero)
                    put("megas", megas)
                    put("status", codigoStatus)
                    put("timestamp", System.currentTimeMillis())
                }
                executarHttp("PUT", endpoint, payload.toString())
                Log.i(TAG, "Status $codigoStatus publicado por Internet para $id")
            } catch (e: Exception) {
                Log.e(TAG, "Erro ao publicar status por Internet: ${e.message}")
            }
        }.start()
    }

    fun verificarPedidosInternetCellB(
        context: Context,
        aoReceberNovoPedido: (id: String, numeroCliente: String, megas: Int, sim: Int) -> Unit
    ) {
        if (!internetAtiva(context)) return

        val baseUrl = obterBaseUrl(context)
        Thread {
            try {
                val endpoint = "$baseUrl/ngsync_send.json"
                val (code, body) = executarHttp("GET", endpoint, null)
                if (code !in 200..299 || body.isBlank() || body == "null") return@Thread

                val root = JSONObject(body)
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val keys = root.keys()

                while (keys.hasNext()) {
                    val k = keys.next()
                    val item = root.optJSONObject(k) ?: continue
                    if (item.optString("status") != "PENDENTE") continue

                    val id = item.optString("id", k).trim()
                    val numero = item.optString("numero").filter { it.isDigit() }.takeLast(9)
                    val megas = item.optInt("megas", 0)
                    val sim = item.optInt("sim", 1).coerceIn(1, 2)

                    if (id.isBlank() || numero.length != 9 || megas <= 0) continue

                    val chaveSync = "SEND:$id"
                    val vistos = (prefs.getStringSet("sync_ids_vistos", emptySet()) ?: emptySet()).toMutableSet()
                    if (chaveSync in vistos) {
                        marcarPedidoRecebidoInternet(baseUrl, k)
                        continue
                    }

                    if (vistos.size > 300) vistos.clear()
                    vistos.add(chaveSync)
                    prefs.edit().putStringSet("sync_ids_vistos", vistos).commit()

                    marcarPedidoRecebidoInternet(baseUrl, k)
                    aoReceberNovoPedido(id, numero, megas, sim)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Erro ao verificar pedidos por Internet: ${e.message}")
            }
        }.start()
    }

    private fun marcarPedidoRecebidoInternet(baseUrl: String, key: String) {
        try {
            val endpoint = "$baseUrl/ngsync_send/$key.json"
            val patch = JSONObject().apply {
                put("status", "RECEBIDO")
                put("recebidoEm", System.currentTimeMillis())
            }
            executarHttp("PATCH", endpoint, patch.toString())
        } catch (_: Exception) {
        }
    }

    fun testarConexao(
        urlTeste: String,
        onResultado: (ok: Boolean, msg: String) -> Unit
    ) {
        val base = urlTeste.trim().trimEnd('/').ifBlank { URL_PADRAO_FIREBASE }
        Thread {
            try {
                val payload = JSONObject().apply {
                    put("app", "NGUIRAZE_NET")
                    put("ts", System.currentTimeMillis())
                }
                val (code, _) = executarHttp("PUT", "$base/ping.json", payload.toString())
                if (code in 200..299) {
                    onResultado(true, "Firebase conectado com sucesso (HTTP $code)")
                } else {
                    onResultado(false, "Firebase respondeu HTTP $code")
                }
            } catch (e: Exception) {
                onResultado(false, "Falha de rede: ${e.message}")
            }
        }.start()
    }

    private fun executarHttp(
        metodo: String,
        urlStr: String,
        jsonBody: String?
    ): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = if (metodo == "PATCH") "POST" else metodo
            if (metodo == "PATCH") {
                setRequestProperty("X-HTTP-Method-Override", "PATCH")
            }
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
        }

        if (jsonBody != null) {
            conn.doOutput = true
            conn.outputStream.use { os ->
                os.write(jsonBody.toByteArray(Charsets.UTF_8))
            }
        }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        conn.disconnect()
        return Pair(code, body)
    }
}
