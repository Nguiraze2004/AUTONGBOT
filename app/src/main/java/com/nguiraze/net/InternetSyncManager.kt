package com.nguiraze.net

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray

object InternetSyncManager {

    private const val TAG = "NGUIRAZE_NET_SYNC"
    private const val PREFS = "nguiraze_net_dados"
    
 // ============================================================
// DIAGNÓSTICO DE SINCRONIZAÇÃO
// ============================================================

private const val CHAVE_DIAGNOSTICO = "sync_diagnostico_historico"

private fun guardarDiagnosticoHttp(
    context: Context,
    metodo: String,
    codigo: Int,
    duracaoMs: Long
) {
    try {
        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        val historico = try {
            JSONArray(
                prefs.getString(CHAVE_DIAGNOSTICO, "[]")
                    ?: "[]"
            )
        } catch (_: Exception) {
            JSONArray()
        }

        val novo = JSONObject().apply {
            put("metodo", metodo)
            put("codigo", codigo)
            put("duracaoMs", duracaoMs)
            put("dataHora", System.currentTimeMillis())
        }

        val atualizado = JSONArray()
        atualizado.put(novo)

        val inicio = (historico.length() - 19).coerceAtLeast(0)

        for (i in inicio until historico.length()) {
            atualizado.put(historico.getJSONObject(i))
        }

        prefs.edit()
            .putString(CHAVE_DIAGNOSTICO, atualizado.toString())
            .apply()

    } catch (e: Exception) {
        Log.e(TAG, "Erro ao guardar diagnóstico", e)
    }
}

    const val URL_PADRAO_FIREBASE =
        "https://autongbot-default-rtdb.firebaseio.com"

    // ============================================================
    // CONFIGURAÇÃO
    // ============================================================

    fun obterBaseUrl(context: Context): String {
        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        val salva = (
            prefs.getString("internet_sync_url", "") ?: ""
        ).trim().trimEnd('/')

        return if (salva.startsWith("http")) {
            salva
        } else {
            URL_PADRAO_FIREBASE
        }
    }

    fun guardarBaseUrl(context: Context, url: String) {
        val limpa = url.trim().trimEnd('/')

        context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        ).edit()
            .putString(
                "internet_sync_url",
                if (limpa.startsWith("http")) {
                    limpa
                } else {
                    URL_PADRAO_FIREBASE
                }
            )
            .apply()
    }

    fun internetAtiva(context: Context): Boolean {
        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        return prefs.getBoolean("internet_sync_ativo", true)
    }

    
// ============================================================
// TESTAR LIGAÇÃO AO FIREBASE
// ============================================================
fun testarConexao(
    context: Context,
    urlDigitada: String,
    callback: (Boolean, String) -> Unit
)
    {
    Thread {
        var sucesso = false
        var mensagem = ""

        try {
            val urlLimpa = urlDigitada
                .trim()
                .trimEnd('/')

            if (
                !urlLimpa.startsWith("https://") &&
                !urlLimpa.startsWith("http://")
            ) {
                throw IllegalArgumentException(
                    "URL inválida. Introduza uma URL HTTP ou HTTPS."
                )
            }

            val endpoint = "$urlLimpa/.json"

            val (codigo, resposta) = executarHttp(
    "GET",
    endpoint,
    null,
    contextoDiagnostico = context
)

            if (codigo in 200..299) {
                sucesso = true

                mensagem = if (resposta.isNotBlank()) {
                    "Ligação Firebase estabelecida com sucesso! HTTP $codigo"
                } else {
                    "Servidor alcançado, mas não devolveu dados."
                }
            } else {
                mensagem = when (codigo) {
                    401, 403 ->
                        "Servidor alcançado, mas sem autorização. Verifique as regras Firebase."

                    404 ->
                        "Servidor alcançado, mas o endereço não foi encontrado."

                    else ->
                        "Falha na ligação. Código HTTP: $codigo"
                }
            }

        } catch (e: Exception) {
            mensagem = "Erro de ligação: ${e.message ?: "Erro desconhecido"}"
            Log.e(TAG, "Teste Firebase falhou", e)
        }

        callback(sucesso, mensagem)

    }.start()
}


    // ============================================================
    // CÁLCULO DO VALOR ESTIMADO
    // ============================================================

    private fun calcularValorEstimado(
        context: Context,
        megas: Int
    ): Int {

        if (megas <= 0) return 0

        return try {
            val prefs = context.getSharedPreferences(
                PREFS,
                Context.MODE_PRIVATE
            )

            val tabela = prefs.getString(
                "tabela_pacotes",
                ""
            ) ?: ""

            if (tabela.isBlank()) return 0

            val pacotes = tabela
                .lines()
                .filter { it.isNotBlank() }
                .mapNotNull { linha ->

                    val partes = linha.trim().split(":")

                    if (partes.size < 2) {
                        return@mapNotNull null
                    }

                    val preco = partes[0].trim().toIntOrNull()
                        ?: return@mapNotNull null

                    val mb = partes[1].trim().toIntOrNull()
                        ?: return@mapNotNull null

                    if (preco <= 0 || mb <= 0) {
                        return@mapNotNull null
                    }

                    Pair(mb, preco)
                }
                .sortedBy { it.first }

            val exato = pacotes.firstOrNull {
                it.first == megas
            }

            if (exato != null) {
                return exato.second
            }

            val superior = pacotes.firstOrNull {
                it.first >= megas
            }

            superior?.second ?: 0

        } catch (e: Exception) {
            Log.e(TAG, "Erro ao calcular valor estimado", e)
            0
        }
    }

    // ============================================================
    // 1. ENVIO DE PEDIDOS DA CENTRAL
    // ============================================================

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
            valorMt = calcularValorEstimado(context, megas)
        )
    }

    fun enviarPedidoParaAgenteInternet(
    context: Context,
    id: String,
    numeroCliente: String,
    megas: Int,
    simSugerido: Int,
    agenteDestino: String,
    nomeCliente: String = "",
    valorMt: Int = calcularValorEstimado(context, megas),
    onResultado: ((Boolean) -> Unit)? = null
) {

        if (!internetAtiva(context)) {
            onResultado?.invoke(false)
            return
        }

        val baseUrl = obterBaseUrl(context)
        val centralDeviceId =
            AgentClusterManager.obterDeviceId(context)

        val agenteNorm =
            AgentClusterManager.normalizarAgenteId(agenteDestino)

        Thread {
            try {
                val endpoint =
                    "$baseUrl/ngsync_send/$id.json"

                val payload = JSONObject().apply {
                    put("id", id)
                    put("numero", numeroCliente)
                    put("nomeCliente", nomeCliente)
                    put("megas", megas)
                    put("valor", valorMt)
                    put("sim", simSugerido.coerceIn(1, 2))
                    put("agenteId", agenteNorm)
                    put("centralDeviceId", centralDeviceId)
                    put("status", "PENDENTE")
                    put("criadoEm", System.currentTimeMillis())
                }
val (code, _) = executarHttp(
    "PUT",
    endpoint,
    payload.toString(),
    contextoDiagnostico = context
)

                val ok = code in 200..299

                if (ok) {
                    val syncPrefs = context.getSharedPreferences(
                        "nguiraze_sms_sync",
                        Context.MODE_PRIVATE
                    )

                    syncPrefs.edit()
                        .putInt(
                            "net_total_enviados",
                            syncPrefs.getInt(
                                "net_total_enviados",
                                0
                            ) + 1
                        )
                        .putLong(
                            "ultima_sync_net",
                            System.currentTimeMillis()
                        )
                        .apply()

                    Log.i(
                        TAG,
                        "Pedido $id enviado para $agenteNorm"
                    )
                } else {
                    Log.w(
                        TAG,
                        "Falha HTTP $code ao enviar pedido $id"
                    )
                }

                onResultado?.invoke(ok)

            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "Erro ao enviar pedido $id: ${e.message}",
                    e
                )

                onResultado?.invoke(false)
            }
        }.start()
    }

    // ============================================================
    // 2. PUBLICAÇÃO DO RESULTADO DO EXECUTOR
    // ============================================================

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
        valorMt: Int = calcularValorEstimado(context, megas)
    ) {

        if (!internetAtiva(context) || id.isBlank()) return

        val baseUrl = obterBaseUrl(context)
        val meuAgente =
            AgentClusterManager.obterMeuAgenteId(context)

        val meuDevice =
            AgentClusterManager.obterDeviceId(context)

        Thread {
            try {
                val endpointStatus =
                    "$baseUrl/ngsync_status/$id.json"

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

                val (codeStatus, _) = executarHttp(
    "PUT",
    endpointStatus,
    payload.toString(),
    contextoDiagnostico = context
)

                if (codeStatus !in 200..299) {
                    Log.w(TAG, "Falha ao publicar status: HTTP $codeStatus")
                    return@Thread
                }

                val endpointSend =
                    "$baseUrl/ngsync_send/$id.json"

                val patchSend = JSONObject().apply {
                    put("status", codigoStatus)
                    put("concluidoEm", System.currentTimeMillis())
                    put("simExecutado", simUsado.coerceIn(1, 2))
                }

                executarHttp(
    "PATCH",
    endpointSend,
    patchSend.toString(),
    contextoDiagnostico = context
)

                Log.i(
                    TAG,
                    "Status $codigoStatus publicado para $id"
                )

            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "Erro ao publicar resultado: ${e.message}",
                    e
                )
            }
        }.start()
    }
    
 // ============================================================
// 3. ESCUTA DE PEDIDOS DO EXECUTOR
// ============================================================

fun verificarPedidosInternetCellB(
    context: Context,
    aoReceberNovoPedido: (
        id: String,
        numeroCliente: String,
        megas: Int,
        sim: Int,
        nomeCliente: String
    ) -> Unit
) {

        if (!internetAtiva(context)) return

        val baseUrl = obterBaseUrl(context)

        val meuAgente =
            AgentClusterManager.obterMeuAgenteId(context)

        val meuDevice =
            AgentClusterManager.obterDeviceId(context)

        Thread {
            try {
                val endpoint =
                    "$baseUrl/ngsync_send.json"

                val (code, body) = executarHttp(
    "GET",
    endpoint,
    null,
    contextoDiagnostico = context
)

                if (
                    code !in 200..299 ||
                    body.isBlank() ||
                    body == "null"
                ) {
                    return@Thread
                }

                val root = JSONObject(body)

                val prefs = context.getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE
                )

                val keys = root.keys()

                while (keys.hasNext()) {
                    val k = keys.next()
                    val item = root.optJSONObject(k) ?: continue

                    if (item.optString("status") != "PENDENTE") {
                        continue
                    }

                    val agenteAlvo =
                        AgentClusterManager.normalizarAgenteId(
                            item.optString(
                                "agenteId",
                                "AGENTE_1"
                            )
                        )

                    if (agenteAlvo != meuAgente) continue

                    val id = item.optString("id", k).trim()

                    val numero = item.optString("numero")
                        .filter { it.isDigit() }
                        .takeLast(9)

                    val megas = item.optInt("megas", 0)

                    val sim = item.optInt(
                        "sim",
                        1
                    ).coerceIn(1, 2)

                    val nomeCliente = item.optString(
    "nomeCliente",
    ""
).trim()

                    if (
                        id.isBlank() ||
                        numero.length != 9 ||
                        megas <= 0
                    ) {
                        continue
                    }

                    val chaveSync = "SEND:$id"

                    val vistos = (
                        prefs.getStringSet(
                            "sync_ids_vistos",
                            emptySet()
                        ) ?: emptySet()
                    ).toMutableSet()

                    if (chaveSync in vistos) {
                        continue
                    }

                   val reservadoPorMim = reservarPedidoAtomico(
    context,
    baseUrl,
    k,
    meuAgente,
    meuDevice
)

                    if (!reservadoPorMim) {
                        Log.w(
                            TAG,
                            "Não foi possível reservar pedido $id"
                        )
                        continue
                    }

                    vistos.add(chaveSync)

                    prefs.edit()
                        .putStringSet("sync_ids_vistos", vistos)
                        .commit()

                    aoReceberNovoPedido(
                        id,
                        numero,
                        megas,
                        sim,
                        nomeCliente
                    )
                }

            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "Erro ao verificar pedidos: ${e.message}",
                    e
                )
            }
        }.start()
    }

    // ============================================================
    // RESERVA DO PEDIDO
    // NOTA: PATCH + GET NÃO É UMA OPERAÇÃO ATÓMICA.
    // ============================================================

    private fun reservarPedidoAtomico(
    context: Context,
    baseUrl: String,
    key: String,
    agenteId: String,
    deviceId: String
): Boolean {
        
        val inicioReserva = System.currentTimeMillis()
        return try {
            val endpoint =
                "$baseUrl/ngsync_send/$key.json"

            val (codeInicial, bodyInicial) =
    executarHttp(
        "GET",
        endpoint,
        null,
        contextoDiagnostico = context
    )

            if (
                codeInicial !in 200..299 ||
                bodyInicial.isBlank() ||
                bodyInicial == "null"
            ) {
                return false
            }

            val atual = JSONObject(bodyInicial)

            if (atual.optString("status") != "PENDENTE") {
                return false
            }

            val patch = JSONObject().apply {
                put("status", "RESERVADO")
                put("agenteId", agenteId)
                put("executorDeviceId", deviceId)
                put("recebidoEm", System.currentTimeMillis())
            }

            val (codePatch, _) = executarHttp(
    "PATCH",
    endpoint,
    patch.toString(),
    contextoDiagnostico = context
)

            if (codePatch !in 200..299) return false

            val (codeGet, bodyGet) =
      executarHttp(
        "GET",
        endpoint,
        null,
        contextoDiagnostico = context
    )

            if (
                codeGet !in 200..299 ||
                bodyGet.isBlank() ||
                bodyGet == "null"
            ) {
                return false
            }

            val confirmado = JSONObject(bodyGet)

            confirmado.optString("executorDeviceId") == deviceId &&
                confirmado.optString("status") == "RESERVADO"

                } catch (e: Exception) {
            Log.e(TAG, "Erro na reserva: ${e.message}", e)
            false
        } finally {
            val duracao = System.currentTimeMillis() - inicioReserva

            Log.i(
                TAG,
                "NGSYNC RESERVA | Pedido: $key | Tempo total: ${duracao}ms"
            )
        }
    }

    // ============================================================
    // 4. HEARTBEAT DO EXECUTOR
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

        val meuAgente =
            AgentClusterManager.obterMeuAgenteId(context)

        val meuDevice =
            AgentClusterManager.obterDeviceId(context)

        Thread {
            try {
                val endpoint =
                    "$baseUrl/ngsync_agents/$meuAgente.json"

                val payload = JSONObject().apply {
                    put("agenteId", meuAgente)
                    put("deviceId", meuDevice)
                    put("lastSeen", System.currentTimeMillis())
                    put("sim1Usados", sim1Usados)
                    put("sim2Usados", sim2Usados)
                    put("filaTamanho", filaTamanho)
                    put("emExecucao", emExecucao)
                }

                executarHttp(
    "PUT",
    endpoint,
    payload.toString(),
    contextoDiagnostico = context
)

            } catch (e: Exception) {
                Log.e(TAG, "Erro no heartbeat: ${e.message}", e)
            }
        }.start()
    }
 

    // ============================================================
    // 5. LIMPEZA REAL E SINCRONIZAÇÃO DA CENTRAL
    // ============================================================

    fun registarLimpezaHistorico(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val agora = System.currentTimeMillis()
        prefs.edit()
            .putLong("historico_limpo_em_ms", agora)
            .remove("central_status_vistos")
            .apply()

        if (!internetAtiva(context)) return
        val baseUrl = obterBaseUrl(context)

        Thread {
            try {
                // Apaga também os estados antigos no Firebase para não acumularem
                executarHttp(
    "DELETE",
    "$baseUrl/ngsync_status.json",
    null,
    contextoDiagnostico = context
)
                Log.i(TAG, "Histórico remoto limpo em $agora")
            } catch (e: Exception) {
                Log.e(TAG, "Erro ao limpar ngsync_status no Firebase: ${e.message}")
            }
        }.start()
    }

    fun sincronizarCentralInternet(
        context: Context,
        aoAtualizar: (() -> Unit)? = null
    ) {
        // 1. Garante que APENAS a Cell Mãe (Central) descarrega dados globais
        if (!internetAtiva(context) || !AgentClusterManager.isCentral(context)) return

        val baseUrl = obterBaseUrl(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val corteLimpezaMs = prefs.getLong("historico_limpo_em_ms", 0L)

        Thread {
            try {
                var houveMudanca = false

                // A. TELEMETRIA DOS AGENTES
                val (codeAgents, bodyAgents) =
    executarHttp(
        "GET",
        "$baseUrl/ngsync_agents.json",
        null,
        contextoDiagnostico = context
    )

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

                        AgentClusterManager.atualizarTelemetriaAgente(
                            context = context,
                            agenteId = obj.optString("agenteId", k),
                            deviceId = obj.optString("deviceId", ""),
                            lastSeen = obj.optLong("lastSeen", 0L),
                            sim1Usados = obj.optInt("sim1Usados", 0),
                            sim2Usados = obj.optInt("sim2Usados", 0)
                        )
                        houveMudanca = true
                    }
                }

                // B. RESULTADOS DOS EXECUTORES
                val (codeStatus, bodyStatus) =
    executarHttp(
        "GET",
        "$baseUrl/ngsync_status.json",
        null,
        contextoDiagnostico = context
    )

                if (
                    codeStatus in 200..299 &&
                    bodyStatus.isNotBlank() &&
                    bodyStatus != "null"
                ) {
                    val rootStatus = JSONObject(bodyStatus)
                    val vistStatus = (
                        prefs.getStringSet("central_status_vistos", emptySet())
                            ?: emptySet()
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
                            codigo !in listOf("CONCLUIDO", "FALHOU", "INCERTO")
                        ) {
                            continue
                        }

                        val ts = st.optLong("timestamp", 0L)

                        // 2. Ignora qualquer registo anterior à última vez que clicaste em "Eliminar histórico"
                        if (ts > 0L && ts <= corteLimpezaMs) {
                            continue
                        }

                        val chaveUnica = "CENTRAL_ST:$id:$codigo"
                        if (chaveUnica in vistStatus) {
                            continue
                        }

                        val numero = st.optString("numero", "")
                        val megas = st.optInt("megas", 0)
                        val valor = st.optInt(
                            "valor",
                            calcularValorEstimado(context, megas)
                        )

                        val agenteId =
                            AgentClusterManager.normalizarAgenteId(
                                st.optString("agenteId", "AGENTE_1")
                            )

                        val deviceId = st.optString("deviceId", "")
                        val sim = st.optInt("sim", 1).coerceIn(1, 2)
                        val tsFinal = if (ts > 0L) ts else System.currentTimeMillis()

                          val sucesso = codigo == "CONCLUIDO"

                        if (sucesso) {
                            val inicioMs = prefs.getLong("inicio_envio_$id", 0L)
                            if (inicioMs > 0L) {
                                val segundosDecorridos = ((tsFinal - inicioMs) / 1000L).coerceAtLeast(1L)
                                SmsOperadoraReceiver.registrarTempoEnvio(prefs, segundosDecorridos)
                                prefs.edit().remove("inicio_envio_$id").apply()
                            }
                        }

                        val statusLegivel = when (codigo) {

                            "CONCLUIDO" -> "Entregue"
                            "INCERTO" -> "Incerto"
                            else -> "Falhou"
                        }

                        val dataHora = SimpleDateFormat(
                            "dd/MM HH:mm",
                            Locale.getDefault()
                        ).format(Date(tsFinal))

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

                        vistStatus.add(chaveUnica)
                        prefs.edit()
                            .putStringSet("central_status_vistos", vistStatus)
                            .commit()

                        AgentClusterManager.registarResultadoExecucao(
                            context,
                            agenteId,
                            sucesso
                        )

                        houveMudanca = true
                    }
                }

                if (houveMudanca) {
                    aoAtualizar?.invoke()
                }

            } catch (e: Exception) {
                Log.e(TAG, "Erro na sincronização da Central: ${e.message}", e)
            }
        }.start()
    }                       

    // ============================================================
    // 6. COMUNICAÇÃO HTTP
    // ============================================================

    private fun executarHttp(
    metodo: String,
    urlStr: String,
    jsonBody: String?,
    contextoDiagnostico: Context? = null
): Pair<Int, String> {

        val conn = (
            URL(urlStr).openConnection() as HttpURLConnection
        )

        try {
            conn.requestMethod =
                if (metodo == "PATCH") "POST" else metodo

            if (metodo == "PATCH") {
                conn.setRequestProperty(
                    "X-HTTP-Method-Override",
                    "PATCH"
                )
            }

            conn.connectTimeout = 8000
            conn.readTimeout = 8000

            conn.setRequestProperty(
                "Content-Type",
                "application/json; charset=UTF-8"
            )

            conn.setRequestProperty(
                "Accept",
                "application/json"
            )

            val inicioHttp = System.currentTimeMillis()

if (jsonBody != null) {
    conn.doOutput = true
    conn.outputStream.use { os ->
        os.write(jsonBody.toByteArray(Charsets.UTF_8))
    }
}

val code = conn.responseCode

            val stream = if (code in 200..299) {
                conn.inputStream
            } else {
                conn.errorStream
            }

            val body = stream
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                ?: ""

            val duracaoHttp =
    System.currentTimeMillis() - inicioHttp

Log.i(
    TAG,
    "NGSYNC HTTP $metodo | Código: $code | Tempo: ${duracaoHttp}ms"
)

contextoDiagnostico?.let { contexto ->
    guardarDiagnosticoHttp(
        context = contexto,
        metodo = metodo,
        codigo = code,
        duracaoMs = duracaoHttp
    )
}
            return Pair(code, body)

        } finally {
            conn.disconnect()
        }
    }
}
