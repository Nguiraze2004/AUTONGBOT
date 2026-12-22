package com.nguiraze.net

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    // ============================================================
    // 1. ENVIO DE PEDIDOS DA CENTRAL PARA UM AGENTE ESPECÍFICO
    // ============================================================

    /**
     * Compatibilidade com chamadas antigas (encaminha para AGENTE_1 por padrão).
     */
    fun enviarPedidoParaCellBInternet(
        context: Context,
        id: String,
        numeroCliente: String,
        megas: Int,
        sim: Int
    ) {
        enviarPedidoParaAgenteInternet(
            context = context,
            id = id,
            numeroCliente = numeroCliente,
            megas = megas,
            simSugerido = sim,
            agenteDestino = "AGENTE_1",
            valorMt = calcularValorEstimado(megas)
        )
    }

    fun enviarPedidoParaAgenteInternet(
        context: Context,
        id: String,
        numeroCliente: String,
        megas: Int,
        simSugerido: Int,
        agenteDestino: String,
        valorMt: Int = calcularValorEstimado(megas),
        onResultado: ((Boolean) -> Unit)? = null
    ) {
        if (!internetAtiva(context)) {
            onResultado?.invoke(false)
            return
        }

        val baseUrl = obterBaseUrl(context)
        val centralDeviceId = AgentClusterManager.obterDeviceId(context)
        val agenteNorm = AgentClusterManager.normalizarAgenteId(agenteDestino)

        Thread {
            try {
                val endpoint = "$baseUrl/ngsync_send/$id.json"
                val payload = JSONObject().apply {
                    put("id", id)
                    put("numero", numeroCliente)
                    put("megas", megas)
                    put("valor", valorMt)
                    put("sim", simSugerido.coerceIn(1, 2))
                    put("agenteId", agenteNorm)
                    put("centralDeviceId", centralDeviceId)
                    put("status", "PENDENTE")
                    put("criadoEm", System.currentTimeMillis())
                }
                val (code, _) = executarHttp("PUT", endpoint, payload.toString())
                val ok = code in 200..299
                if (ok) {
                    val syncPrefs = context.getSharedPreferences("nguiraze_sms_sync", Context.MODE_PRIVATE)
                    syncPrefs.edit()
                        .putInt("net_total_enviados", syncPrefs.getInt("net_total_enviados", 0) + 1)
                        .putLong("ultima_sync_net", System.currentTimeMillis())
                        .apply()
                    Log.i(TAG, "Pedido $id despachado via Firebase para $agenteNorm ($numeroCliente • ${megas}MB)")
                } else {
                    Log.w(TAG, "Falha HTTP $code ao enviar pedido $id para $agenteNorm")
                }
                onResultado?.invoke(ok)
            } catch (e: Exception) {
                Log.e(TAG, "Erro de rede ao enviar pedido $id para $agenteNorm: ${e.message}")
                onResultado?.invoke(false)
            }
        }.start()
    }

    // ============================================================
    // 2. PUBLICAÇÃO DE RESULTADO PELO EXECUTOR
    // ============================================================

    /**
     * Compatibilidade com chamadas antigas.
     */
    fun publicarStatusExecucaoInternet(
        context: Context,
        id: String,
        numero: String,
        megas: Int,
        codigoStatus: String
    ) {
        publicarStatusExecucaoDetalhado(
            context = context,
            id = id,
            numero = numero,
            megas = megas,
            codigoStatus = codigoStatus,
            simUsado = 1
        )
    }

    fun publicarStatusExecucaoDetalhado(
        context: Context,
        id: String,
        numero: String,
        megas: Int,
        codigoStatus: String,
        simUsado: Int,
        valorMt: Int = calcularValorEstimado(megas)
    ) {
        if (!internetAtiva(context) || id.isBlank()) return

        val baseUrl = obterBaseUrl(context)
        val meuAgente = AgentClusterManager.obterMeuAgenteId(context)
        val meuDevice = AgentClusterManager.obterDeviceId(context)

        Thread {
            try {
                // 1. Grava o resultado detalhado em ngsync_status/$id.json
                val endpointStatus = "$baseUrl/ngsync_status/$id.json"
                val payload = JSONObject().apply {
                    put("id", id)
                    put("numero", numero)
                    put("megas", megas)
                    put("valor", valorMt)
                    put("status", codigoStatus)
                    put("agenteId", meuAgente)
                    put("deviceId", meuDevice)
                    put("sim", simUsado.coerceIn(1, 2))
                    put("timestamp", System.currentTimeMillis())
                }
                executarHttp("PUT", endpointStatus, payload.toString())

                // 2. Atualiza estado final também em ngsync_send/$id.json
                val endpointSend = "$baseUrl/ngsync_send/$id.json"
                val patchSend = JSONObject().apply {
                    put("status", codigoStatus)
                    put("concluidoEm", System.currentTimeMillis())
                    put("simExecutado", simUsado.coerceIn(1, 2))
                }
                executarHttp("PATCH", endpointSend, patchSend.toString())

                Log.i(TAG, "Status $codigoStatus publicado ($meuAgente • SIM $simUsado) para $id")
            } catch (e: Exception) {
                Log.e(TAG, "Erro ao publicar status detalhado: ${e.message}")
            }
        }.start()
    }

    // ============================================================
    // 3. ESCUTA DO EXECUTOR COM FILTRO DE AGENTE + RESERVA ATÓMICA
    // ============================================================

    fun verificarPedidosInternetCellB(
        context: Context,
        aoReceberNovoPedido: (id: String, numeroCliente: String, megas: Int, sim: Int) -> Unit
    ) {
        if (!internetAtiva(context)) return

        val baseUrl = obterBaseUrl(context)
        val meuAgente = AgentClusterManager.obterMeuAgenteId(context)
        val meuDevice = AgentClusterManager.obterDeviceId(context)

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

                    // Filtra apenas pedidos destinados a ESTE agente
                    val agenteAlvo = AgentClusterManager.normalizarAgenteId(
                        item.optString("agenteId", "AGENTE_1")
                    )
                    if (agenteAlvo != meuAgente) continue

                    val id = item.optString("id", k).trim()
                    val numero = item.optString("numero").filter { it.isDigit() }.takeLast(9)
                    val megas = item.optInt("megas", 0)
                    val sim = item.optInt("sim", 1).coerceIn(1, 2)

                    if (id.isBlank() || numero.length != 9 || megas <= 0) continue

                    val chaveSync = "SEND:$id"
                    val vistos = (prefs.getStringSet("sync_ids_vistos", emptySet()) ?: emptySet()).toMutableSet()
                    if (chaveSync in vistos) {
                        reservarPedidoAtomico(baseUrl, k, meuAgente, meuDevice)
                        continue
                    }

                    // Reserva atómica: grava reserva e confirma leitura no servidor antes de executar
                    val reservadoPorMim = reservarPedidoAtomico(baseUrl, k, meuAgente, meuDevice)
                    if (!reservadoPorMim) {
                        Log.w(TAG, "Reserva atómica do pedido $id perdida para outro dispositivo.")
                        continue
                    }

                    if (vistos.size > 400) vistos.clear()
                    vistos.add(chaveSync)
                    prefs.edit().putStringSet("sync_ids_vistos", vistos).commit()

                    aoReceberNovoPedido(id, numero, megas, sim)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Erro ao verificar pedidos do $meuAgente: ${e.message}")
            }
        }.start()
    }

    /**
     * Reserva atómica: marca RESERVADO com o deviceId deste telefone e confirma via GET
     * para impedir que dois dispositivos executem o mesmo pedido.
     */
    private fun reservarPedidoAtomico(
        baseUrl: String,
        key: String,
        agenteId: String,
        deviceId: String
    ): Boolean {
        return try {
            val endpoint = "$baseUrl/ngsync_send/$key.json"
            val patch = JSONObject().apply {
                put("status", "RESERVADO")
                put("agenteId", agenteId)
                put("executorDeviceId", deviceId)
                put("recebidoEm", System.currentTimeMillis())
            }
            val (codePatch, _) = executarHttp("PATCH", endpoint, patch.toString())
            if (codePatch !in 200..299) return false

            val (codeGet, bodyGet) = executarHttp("GET", endpoint, null)
            if (codeGet !in 200..299 || bodyGet.isBlank() || bodyGet == "null") return false

            val confirmado = JSONObject(bodyGet)
            confirmado.optString("executorDeviceId") == deviceId
        } catch (_: Exception) {
            false
        }
    }

    // ============================================================
    // 4. HEARTBEAT DO EXECUTOR (PRESENÇA ONLINE / OFFLINE)
    // ============================================================

    fun publicarHeartbeatExecutor(
        context: Context,
        sim1Usados: Int,
        sim2Usados: Int,
        filaTamanho: Int,
        emExecucao: Boolean
    ) {
        if (!internetAtiva(context)) return

        val baseUrl = obterBaseUrl(context)
        val meuAgente = AgentClusterManager.obterMeuAgenteId(context)
        val meuDevice = AgentClusterManager.obterDeviceId(context)

        Thread {
            try {
                val endpoint = "$baseUrl/ngsync_agents/$meuAgente.json"
                val payload = JSONObject().apply {
                    put("agenteId", meuAgente)
                    put("deviceId", meuDevice)
                    put("lastSeen", System.currentTimeMillis())
                    put("sim1Usados", sim1Usados)
                    put("sim2Usados", sim2Usados)
                    put("filaTamanho", filaTamanho)
                    put("emExecucao", emExecucao)
                }
                executarHttp("PUT", endpoint, payload.toString())
            } catch (_: Exception) {
            }
        }.start()
    }

    
    // ============================================================
    // 5. SINCRONIZAÇÃO DA CENTRAL (TELEMETRIA + RESULTADOS)
    // ============================================================

    fun sincronizarCentralInternet(
        context: Context,
        aoAtualizar: (() -> Unit)? = null
    ) {
        if (!internetAtiva(context)) return

        val baseUrl = obterBaseUrl(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        Thread {
            try {
                var houveMudanca = false

                // A. LER PRESENÇA DOS AGENTES
                val (codeAgents, bodyAgents) =
                    executarHttp("GET", "$baseUrl/ngsync_agents.json", null)

                if (
                    codeAgents in 200..299 &&
                    bodyAgents.isNotBlank() &&
                    bodyAgents != "null"
                ) {
                    val rootAgents = JSONObject(bodyAgents)
                    val keys = rootAgents.keys()

                    while (keys.hasNext()) {
                        val k = keys.next()
                        val obj = rootAgents.optJSONObject(k) ?: continue

                        val agenteId = obj.optString("agenteId", k)
                        val deviceId = obj.optString("deviceId", "")
                        val lastSeen = obj.optLong("lastSeen", 0L)
                        val s1 = obj.optInt("sim1Usados", 0)
                        val s2 = obj.optInt("sim2Usados", 0)

                        AgentClusterManager.atualizarTelemetriaAgente(
                            context = context,
                            agenteId = agenteId,
                            deviceId = deviceId,
                            lastSeen = lastSeen,
                            sim1Usados = s1,
                            sim2Usados = s2
                        )

                        houveMudanca = true
                    }
                }

                // B. LER RESULTADOS DOS EXECUTORES
                val (codeStatus, bodyStatus) =
                    executarHttp("GET", "$baseUrl/ngsync_status.json", null)

                if (
                    codeStatus in 200..299 &&
                    bodyStatus.isNotBlank() &&
                    bodyStatus != "null"
                ) {
                    val rootStatus = JSONObject(bodyStatus)

                    val vistStatus = (
                        prefs.getStringSet(
                            "central_status_vistos",
                            emptySet()
                        ) ?: emptySet()
                    ).toMutableSet()

                    val keys = rootStatus.keys()

                    while (keys.hasNext()) {
                        val k = keys.next()
                        val st = rootStatus.optJSONObject(k) ?: continue

                        val id = st.optString("id", k).trim()
                        val codigo = st.optString("status", "")
                            .uppercase(Locale.ROOT)

                        if (
                            id.isBlank() ||
                            codigo !in listOf(
                                "CONCLUIDO",
                                "FALHOU",
                                "INCERTO"
                            )
                        ) continue

                        val chaveUnica = "CENTRAL_ST:$id:$codigo"

                        if (chaveUnica in vistStatus) continue

                        val numero = st.optString("numero", "")
                        val megas = st.optInt("megas", 0)
                        val valor = st.optInt(
                            "valor",
                            calcularValorEstimado(megas)
                        )

                        val agenteId =
                            AgentClusterManager.normalizarAgenteId(
                                st.optString("agenteId", "AGENTE_1")
                            )

                        val deviceId = st.optString("deviceId", "")
                        val sim = st.optInt("sim", 1).coerceIn(1, 2)
                        val ts = st.optLong(
                            "timestamp",
                            System.currentTimeMillis()
                        )

                        val sucesso = codigo == "CONCLUIDO"

                        AgentClusterManager.registarResultadoExecucao(
                            context,
                            agenteId,
                            sucesso
                        )

                        val statusLegivel = when (codigo) {
                            "CONCLUIDO" -> "Entregue"
                            "INCERTO" -> "Incerto"
                            else -> "Falhou"
                        }

                        val dataHora = SimpleDateFormat(
                            "dd/MM HH:mm",
                            Locale.getDefault()
                        ).format(Date(ts))

                        // C. GRAVAR PELO GESTOR CENTRALIZADO
                        // Mesmo pedidoId atualiza o registo existente.
                        HistoricoManager.guardar(
                            context = context,
                            numero = numero,
                            megas = megas,
                            valor = valor,
                            hora = dataHora,
                            simInfo = "$agenteId • SIM $sim",
                            status = statusLegivel,
                            pedidoId = id,
                            agenteId = agenteId,
                            deviceId = deviceId
                        )

                        // D. REGISTAR ESTADO SINCRONIZADO
                        if (vistStatus.size > 500) {
                            vistStatus.clear()
                        }

                        vistStatus.add(chaveUnica)

                        prefs.edit()
                            .putStringSet(
                                "central_status_vistos",
                                vistStatus
                            )
                            .commit()

                        houveMudanca = true

                        Log.i(
                            TAG,
                            "Histórico sincronizado: pedido=$id, " +
                                "agente=$agenteId, estado=$statusLegivel"
                        )
                    }
                }

                if (houveMudanca) {
                    aoAtualizar?.invoke()
                }

            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "Erro na sincronização da Central: ${e.message}",
                    e
                )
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
