package com.nguiraze.net

import android.content.Context
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Gere a arquitetura Multi-Telefone da NGUIRAZE NET:
 * - Identidade única de cada telefone (deviceId)
 * - Papel do dispositivo: CENTRAL (Cell Mãe) ou EXECUTOR (Agente 1, 2, 3...)
 * - Sequência automática unidirecional com salto de agentes offline e limites diários
 */
object AgentClusterManager {

    private const val PREFS = "nguiraze_net_dados"
    private const val CLUSTER_PREFS = "nguiraze_cluster_prefs"

    const val PAPEL_CENTRAL = "CENTRAL"
    const val PAPEL_EXECUTOR = "EXECUTOR"

    // Se o executor não enviar heartbeat há mais de 120s, é considerado OFFLINE
    const val HEARTBEAT_TIMEOUT_MS = 120_000L

    data class AgenteInfo(
        val agenteId: String,          // Ex: "AGENTE_1", "AGENTE_2"
        val nome: String,              // Ex: "Agente 1 (Telefone B)"
        val numeroSms: String,         // Número do chip do telefone executor (canal reserva SMS)
        val limiteDiario: Int,         // Limite diário de transferências concluídas/em curso
        val ativo: Boolean,            // Se está habilitado na Central
        val deviceIdVinculado: String, // ID único do aparelho físico associado
        val lastSeen: Long,            // Último heartbeat recebido (epoch ms)
        val concluidosHoje: Int,       // Transferências concluídas hoje
        val emExecucao: Int,           // Pedidos atualmente reservados/em execução
        val sim1Usados: Int,           // Contador local reportado do SIM 1
        val sim2Usados: Int            // Contador local reportado do SIM 2
    ) {
        fun isOnline(agora: Long = System.currentTimeMillis()): Boolean {
            return lastSeen > 0L && (agora - lastSeen) <= HEARTBEAT_TIMEOUT_MS
        }

        // Considera tanto o registo local (concluidos + emExecucao) como a telemetria dos SIMs
        fun totalComprometidoHoje(): Int = maxOf(concluidosHoje + emExecucao, sim1Usados + sim2Usados)

        fun atingiuLimite(): Boolean = totalComprometidoHoje() >= limiteDiario
    }

    // ============================================================
    // 1. IDENTIDADE DO TELEFONE E PAPEL (CENTRAL vs EXECUTOR)
    // ============================================================

    fun obterDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences(CLUSTER_PREFS, Context.MODE_PRIVATE)
        val existente = prefs.getString("device_id", "") ?: ""
        if (existente.isNotBlank()) return existente

        val androidId = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
        } catch (_: Exception) {
            ""
        }

        val gerado = if (androidId.isNotBlank() && androidId != "9774d56d682e549c") {
            "DEV_${androidId.uppercase(Locale.ROOT)}"
        } else {
            "DEV_${UUID.randomUUID().toString().replace("-", "").take(12).uppercase(Locale.ROOT)}"
        }

        prefs.edit().putString("device_id", gerado).commit()
        return gerado
    }

    /**
     * Mantém compatibilidade com os valores antigos ("A1" = Central, "A2" = Executor)
     */
    fun obterPapelDispositivo(context: Context): String {
        val mainPrefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val legado = mainPrefs.getString("papel_aparelho", "") ?: ""
        val clusterPrefs = context.getSharedPreferences(CLUSTER_PREFS, Context.MODE_PRIVATE)
        val novo = clusterPrefs.getString("papel_cluster", "") ?: ""

        return when {
            novo == PAPEL_CENTRAL || novo == PAPEL_EXECUTOR -> novo
            legado == "A2" -> PAPEL_EXECUTOR
            else -> PAPEL_CENTRAL
        }
    }

    fun definirPapelDispositivo(context: Context, papel: String) {
        val normalizado = if (papel == PAPEL_EXECUTOR) PAPEL_EXECUTOR else PAPEL_CENTRAL
        context.getSharedPreferences(CLUSTER_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("papel_cluster", normalizado)
            .commit()

        // Sincroniza chave legada para não quebrar telas antigas
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("papel_aparelho", if (normalizado == PAPEL_EXECUTOR) "A2" else "A1")
            .commit()
    }

    fun isCentral(context: Context): Boolean = obterPapelDispositivo(context) == PAPEL_CENTRAL
    fun isExecutor(context: Context): Boolean = obterPapelDispositivo(context) == PAPEL_EXECUTOR

    fun obterMeuAgenteId(context: Context): String {
        val prefs = context.getSharedPreferences(CLUSTER_PREFS, Context.MODE_PRIVATE)
        val id = prefs.getString("meu_agente_id", "AGENTE_1") ?: "AGENTE_1"
        return normalizarAgenteId(id)
    }

    fun definirMeuAgenteId(context: Context, agenteId: String) {
        val limpo = normalizarAgenteId(agenteId)
        context.getSharedPreferences(CLUSTER_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("meu_agente_id", limpo)
            .commit()
    }

    fun normalizarAgenteId(raw: String): String {
        val limpo = raw.trim().uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9_]"), "_")
        return limpo.ifBlank { "AGENTE_1" }
    }

    // ============================================================
    // 2. GESTÃO DA LISTA DE AGENTES NA CENTRAL
    // ============================================================

    private fun verificarResetDiarioCluster(context: Context) {
        val prefs = context.getSharedPreferences(CLUSTER_PREFS, Context.MODE_PRIVATE)
        val hoje = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val dataSalva = prefs.getString("data_sequencia", "") ?: ""

        if (dataSalva != hoje) {
            val agentes = listarAgentes(context)
            val arr = JSONArray()
            for (ag in agentes) {
                arr.put(
                    agenteParaJson(
                        ag.copy(
                            concluidosHoje = 0,
                            emExecucao = 0,
                            sim1Usados = 0,
                            sim2Usados = 0
                        )
                    )
                )
            }
            prefs.edit()
                .putString("data_sequencia", hoje)
                .putInt("indice_sequencia_atual", 0) // Novo dia reinicia no Agente 1
                .putString("agentes_cadastrados", arr.toString())
                .commit()
        }
    }

    fun listarAgentes(context: Context): List<AgenteInfo> {
        val prefs = context.getSharedPreferences(CLUSTER_PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString("agentes_cadastrados", "") ?: ""

        if (raw.isBlank()) {
            // Inicializa com Agente 1 por padrão (compatível com configuração antiga)
            val syncPrefs = context.getSharedPreferences("nguiraze_sms_sync", Context.MODE_PRIVATE)
            val numAntigo = syncPrefs.getString("numero_outro_telemovel", "") ?: ""
            val padrao = AgenteInfo(
                agenteId = "AGENTE_1",
                nome = "Agente 1 (Telefone B)",
                numeroSms = numAntigo,
                limiteDiario = 20,
                ativo = true,
                deviceIdVinculado = "",
                lastSeen = 0L,
                concluidosHoje = 0,
                emExecucao = 0,
                sim1Usados = 0,
                sim2Usados = 0
            )
            salvarListaAgentes(context, listOf(padrao))
            return listOf(padrao)
        }

        return try {
            val arr = JSONArray(raw)
            val lista = mutableListOf<AgenteInfo>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                lista.add(jsonParaAgente(obj))
            }
            lista
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun salvarOuAtualizarAgente(
        context: Context,
        agenteId: String,
        nome: String,
        numeroSms: String,
        limiteDiario: Int,
        ativo: Boolean
    ) {
        val idNorm = normalizarAgenteId(agenteId)
        val lista = listarAgentes(context).toMutableList()
        val idx = lista.indexOfFirst { it.agenteId == idNorm }
        val digitosSms = numeroSms.filter { it.isDigit() }.let {
            if (it.length == 12 && it.startsWith("258")) it.takeLast(9) else it
        }

        if (idx >= 0) {
            val atual = lista[idx]
            lista[idx] = atual.copy(
                nome = nome.ifBlank { atual.nome },
                numeroSms = digitosSms,
                limiteDiario = limiteDiario.coerceIn(1, 500),
                ativo = ativo
            )
        } else {
            lista.add(
                AgenteInfo(
                    agenteId = idNorm,
                    nome = nome.ifBlank { idNorm },
                    numeroSms = digitosSms,
                    limiteDiario = limiteDiario.coerceIn(1, 500),
                    ativo = ativo,
                    deviceIdVinculado = "",
                    lastSeen = 0L,
                    concluidosHoje = 0,
                    emExecucao = 0,
                    sim1Usados = 0,
                    sim2Usados = 0
                )
            )
        }
        salvarListaAgentes(context, lista)
    }

    fun removerAgente(context: Context, agenteId: String) {
        val idNorm = normalizarAgenteId(agenteId)
        val lista = listarAgentes(context).filterNot { it.agenteId == idNorm }
        salvarListaAgentes(context, lista)
        if (lista.isEmpty() || obterIndiceSequenciaAtual(context) >= lista.size) {
            definirIndiceSequenciaManual(context, 0)
        }
    }

    private fun salvarListaAgentes(context: Context, lista: List<AgenteInfo>) {
        val arr = JSONArray()
        lista.forEach { arr.put(agenteParaJson(it)) }
        context.getSharedPreferences(CLUSTER_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("agentes_cadastrados", arr.toString())
            .commit()
    }

    // ============================================================
    // 3. DISTRIBUIÇÃO SEQUENCIAL UNIDIRECIONAL (REGRA DA CENTRAL)
    // ============================================================

    fun obterIndiceSequenciaAtual(context: Context): Int {
        verificarResetDiarioCluster(context)
        return context.getSharedPreferences(CLUSTER_PREFS, Context.MODE_PRIVATE)
            .getInt("indice_sequencia_atual", 0)
            .coerceAtLeast(0)
    }

    fun definirIndiceSequenciaManual(context: Context, indice: Int) {
        context.getSharedPreferences(CLUSTER_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt("indice_sequencia_atual", indice.coerceAtLeast(0))
            .commit()
    }

    /**
     * Seleciona o agente para o próximo pedido seguindo estritamente as regras:
     * 1. Começa no índice atual da sequência (nunca volta atrás automaticamente).
     * 2. Se o agente atual atingiu o limite diário, avança definitivamente o ponteiro.
     * 3. Se o agente atual estiver offline (e o canal SMS não estiver configurado como fallback),
     *    salta temporariamente para o próximo agente online sem retroceder a sequência.
     * 4. Se todos estiverem indisponíveis ou no limite, retorna null (pedido fica pendente na Central).
     */
    fun selecionarAgenteParaPedido(
        context: Context,
        permitirFallbackSmsOffline: Boolean = false
    ): AgenteInfo? {
        verificarResetDiarioCluster(context)
        val lista = listarAgentes(context)
        if (lista.isEmpty()) return null

        val agora = System.currentTimeMillis()
        var indicePonteiro = obterIndiceSequenciaAtual(context).coerceIn(0, lista.size)
        if (indicePonteiro >= lista.size) return null

        var escolhido: AgenteInfo? = null

        for (i in indicePonteiro until lista.size) {
            val candidato = lista[i]

            if (!candidato.ativo || candidato.atingiuLimite()) {
                if (i == indicePonteiro) indicePonteiro = i + 1
                continue
            }

            val disponivel = candidato.isOnline(agora) ||
                (permitirFallbackSmsOffline && candidato.numeroSms.length == 9)

            if (disponivel) {
                escolhido = candidato
                break
            }
            // Se estiver offline, salta temporariamente no loop sem voltar para trás
        }

        definirIndiceSequenciaManual(context, indicePonteiro)
        return escolhido
    }

    /**
     * Reserva 1 vaga no agente escolhido no momento do despacho do pedido.
     */
    fun registarPedidoDespachado(context: Context, agenteId: String) {
        val idNorm = normalizarAgenteId(agenteId)
        val lista = listarAgentes(context).map { ag ->
            if (ag.agenteId == idNorm) {
                ag.copy(emExecucao = ag.emExecucao + 1)
            } else {
                ag
            }
        }
        salvarListaAgentes(context, lista)
    }

    /**
     * Atualiza contadores quando o executor devolve o resultado final (CONCLUIDO / FALHOU / INCERTO).
     */
    fun registarResultadoExecucao(
        context: Context,
        agenteId: String,
        sucesso: Boolean
    ) {
        val idNorm = normalizarAgenteId(agenteId)
        val lista = listarAgentes(context).map { ag ->
            if (ag.agenteId == idNorm) {
                val novoEmExec = (ag.emExecucao - 1).coerceAtLeast(0)
                val novosConcluidos = if (sucesso) ag.concluidosHoje + 1 else ag.concluidosHoje
                ag.copy(
                    emExecucao = novoEmExec,
                    concluidosHoje = novosConcluidos
                )
            } else {
                ag
            }
        }
        salvarListaAgentes(context, lista)

        // Se atingiu o limite após concluir, já avança o ponteiro da sequência
        val indiceAtual = obterIndiceSequenciaAtual(context)
        if (indiceAtual < lista.size && lista[indiceAtual].agenteId == idNorm && lista[indiceAtual].atingiuLimite()) {
            definirIndiceSequenciaManual(context, (indiceAtual + 1).coerceAtMost(lista.size))
        }
    }

    /**
     * Atualiza dados de presença (Heartbeat) recebidos do Firebase para cada agente.
     * Se o agente atual atingir o limite pela telemetria (SIM1 + SIM2), avança automaticamente o turno.
     */
    fun atualizarTelemetriaAgente(
        context: Context,
        agenteId: String,
        deviceId: String,
        lastSeen: Long,
        sim1Usados: Int,
        sim2Usados: Int
    ) {
        val idNorm = normalizarAgenteId(agenteId)
        val lista = listarAgentes(context).map { ag ->
            if (ag.agenteId == idNorm) {
                ag.copy(
                    deviceIdVinculado = deviceId.ifBlank { ag.deviceIdVinculado },
                    lastSeen = maxOf(ag.lastSeen, lastSeen),
                    sim1Usados = sim1Usados,
                    sim2Usados = sim2Usados
                )
            } else {
                ag
            }
        }
        salvarListaAgentes(context, lista)

        // Se o agente atual bateu o limite via telemetria (SIM1 + SIM2), avança já para o próximo
        val indiceAtual = obterIndiceSequenciaAtual(context)
        if (indiceAtual < lista.size && lista[indiceAtual].agenteId == idNorm && lista[indiceAtual].atingiuLimite()) {
            definirIndiceSequenciaManual(context, (indiceAtual + 1).coerceAtMost(lista.size))
        }
    }

    private fun agenteParaJson(ag: AgenteInfo): JSONObject = JSONObject().apply {
        put("agenteId", ag.agenteId)
        put("nome", ag.nome)
        put("numeroSms", ag.numeroSms)
        put("limiteDiario", ag.limiteDiario)
        put("ativo", ag.ativo)
        put("deviceIdVinculado", ag.deviceIdVinculado)
        put("lastSeen", ag.lastSeen)
        put("concluidosHoje", ag.concluidosHoje)
        put("emExecucao", ag.emExecucao)
        put("sim1Usados", ag.sim1Usados)
        put("sim2Usados", ag.sim2Usados)
    }

    private fun jsonParaAgente(obj: JSONObject): AgenteInfo = AgenteInfo(
        agenteId = normalizarAgenteId(obj.optString("agenteId", "AGENTE_1")),
        nome = obj.optString("nome", "Agente"),
        numeroSms = obj.optString("numeroSms", ""),
        limiteDiario = obj.optInt("limiteDiario", 20).coerceIn(1, 500),
        ativo = obj.optBoolean("ativo", true),
        deviceIdVinculado = obj.optString("deviceIdVinculado", ""),
        lastSeen = obj.optLong("lastSeen", 0L),
        concluidosHoje = obj.optInt("concluidosHoje", 0),
        emExecucao = obj.optInt("emExecucao", 0),
        sim1Usados = obj.optInt("sim1Usados", 0),
        sim2Usados = obj.optInt("sim2Usados", 0)
    )
}
