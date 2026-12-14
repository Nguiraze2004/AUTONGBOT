package com.nguiraze.net

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FilaExecutorService : Service() {

    companion object {
        const val ACTION_INICIAR = "com.nguiraze.net.INICIAR_FILA"
        const val ACTION_PARAR = "com.nguiraze.net.PARAR_FILA"
        const val ACTION_NOVO_PEDIDO = "com.nguiraze.net.NOVO_PEDIDO_SMS"
        const val ACTION_USSD_TERMINADO = "com.nguiraze.net.USSD_TERMINADO"
        const val ACTION_PROCESSAR_FILA = "com.nguiraze.net.PROCESSAR_FILA"
        const val ACTION_ESTADO_ATUALIZADO = "com.nguiraze.net.ESTADO_FILA_ATUALIZADO"
        const val ACTION_DEFINIR_SIM_MANUAL = "com.nguiraze.net.DEFINIR_SIM_MANUAL"
        const val ACTION_SIM_AUTOMATICO = "com.nguiraze.net.SIM_AUTOMATICO"
        const val EXTRA_SIM = "extra_sim"

        private const val TAG = "NGUIRAZE_FILA"
        private const val CHANNEL_ID = "nguiraze_executor"
        private const val NOTIFICATION_ID = 2001

        // Janela máxima da sessão USSD: 90 segundos. Watchdog com 82 segundos dá margem de fecho/broadcast.
        private const val DURACAO_MAXIMA_SESSAO_MS = 90_000L
        private const val TIMEOUT_USSD_MS = 82_000L
        private const val DEBOUNCE_FILA_MS = 400L
        private const val MAX_FALHAS_RECUPERAVEIS_CONSECUTIVAS = 3
        private const val MAX_IDS_HISTORICO_DEDUP = 500
    }

    private val preferencias by lazy {
        getSharedPreferences("nguiraze_net_dados", Context.MODE_PRIVATE)
    }

    private val ussdPedidoPrefs by lazy {
        getSharedPreferences("ussd_pedido_ativo", Context.MODE_PRIVATE)
    }

    private val debugPrefs by lazy {
        getSharedPreferences("ussd_debug", Context.MODE_PRIVATE)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var receptorRegistado = false
    private var processandoFila = false

    private val runnableProcessarFila = Runnable {
        processarProximaFilaInterno()
    }

    private val watchdogUssd = Runnable {
        val pedidoAtual = preferencias.getString("pedido_em_curso", "") ?: ""
        if (pedidoAtual.isBlank()) return@Runnable

        val estadoAtual = (debugPrefs.getString("ultimo_estado_ussd", "") ?: "").trim()
        if (estadoAtual.isBlank() || estadoAtual == "EM_CURSO") {
            Log.w(TAG, "Watchdog atingido (${TIMEOUT_USSD_MS} ms) com sessão ainda em curso. A encerrar.")
            val pedidoObj = try {
                JSONObject(pedidoAtual)
            } catch (_: Exception) {
                null
            }
            val idPedido = pedidoObj?.optString("id")?.trim().orEmpty()
            val tsInicio = ussdPedidoPrefs.getLong("timestamp", 0L)

            debugPrefs.edit()
                .putString("sessao_id", idPedido)
                .putLong("sessao_inicio_ms", tsInicio)
                .putString("ultima_assinatura", "")
                .putLong("hora_ultima_assinatura", 0L)
                .putString("ultimo_estado_ussd", "ENCERRADO_TIMEOUT")
                .putString("ultimo_resultado", "Tempo esgotado aguardando confirmação final do *162#")
                .putString("ultimo_erro_ussd", "Watchdog encerrou após ${TIMEOUT_USSD_MS} ms")
                .commit()

            finalizarPedidoEContinuar()
        }
    }

    private val novoPedidoReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_NOVO_PEDIDO -> {
                    Log.i(TAG, "Novo pedido SMS/NGSYNC recebido. A verificar fila.")
                    notificarEstadoAtualizado()
                    agendarProcessamentoFila()
                }
                ACTION_USSD_TERMINADO -> {
                    Log.i(TAG, "Broadcast USSD_TERMINADO recebido. A consultar estado da sessão.")
                    finalizarPedidoEContinuar()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        criarCanalNotificacao()
        registarReceptor()
        recuperarEstadoAposRecriacao()
        Log.i(TAG, "Serviço criado.")
    }

    private fun recuperarEstadoAposRecriacao() {
        verificarNovoDia()

        val pedidoEmCurso = preferencias.getString("pedido_em_curso", "") ?: ""
        if (pedidoEmCurso.isBlank()) return

        val estadoUssd = (debugPrefs.getString("ultimo_estado_ussd", "") ?: "").trim()
        if (estadoUssd in setOf("CONCLUIDO", "FALHOU", "INCERTO", "ENCERRADO_TIMEOUT")) {
            finalizarPedidoEContinuar()
            return
        }

        val tsInicio = ussdPedidoPrefs.getLong("timestamp", 0L)
        if (tsInicio > 0L) {
            val decorrido = System.currentTimeMillis() - tsInicio
            if (decorrido >= DURACAO_MAXIMA_SESSAO_MS) {
                handler.post(watchdogUssd)
            } else {
                val restante = (TIMEOUT_USSD_MS - decorrido).coerceAtLeast(1_000L)
                handler.removeCallbacks(watchdogUssd)
                handler.postDelayed(watchdogUssd, restante)
            }
        } else {
            agendarWatchdog()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PARAR) {
            cancelarWatchdog()
            handler.removeCallbacks(runnableProcessarFila)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            stopSelf()
            return START_NOT_STICKY
        }

        val notificacao = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle("NGUIRAZE NET")
            .setContentText("Executor da fila ativo")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        startForeground(NOTIFICATION_ID, notificacao)
        recuperarEstadoAposRecriacao()

        when (intent?.action) {
            ACTION_DEFINIR_SIM_MANUAL -> {
                val simEscolhido = (intent.getIntExtra(EXTRA_SIM, 1)).coerceIn(1, 2)
                verificarNovoDia()
                val limite = preferencias.getInt("limite_diario_sim", 10).coerceIn(1, 100)
                val usadosSimEscolhido = if (simEscolhido == 1) {
                    preferencias.getInt("sim1_usados", 0)
                } else {
                    preferencias.getInt("sim2_usados", 0)
                }

                if (usadosSimEscolhido < limite) {
                    preferencias.edit()
                        .putBoolean("modo_sim_manual", true)
                        .putInt("sim_manual", simEscolhido)
                        .putInt("sim_selecionado", simEscolhido)
                        .putBoolean("fila_pausada", false)
                        .putString("tipo_pausa_fila", "")
                        .putString("motivo_pausa_fila", "")
                        .putInt("falhas_recuperaveis_consecutivas", 0)
                        .commit()
                    Log.i(TAG, "Modo manual definido para SIM $simEscolhido; fila retomada.")
                } else {
                    val msgLimite = "Limite diário ($limite) atingido no SIM $simEscolhido (modo manual)"
                    preferencias.edit()
                        .putBoolean("modo_sim_manual", true)
                        .putInt("sim_manual", simEscolhido)
                        .putInt("sim_selecionado", simEscolhido)
                        .putBoolean("fila_pausada", true)
                        .putString("tipo_pausa_fila", "LIMITE_DIARIO")
                        .putString("motivo_pausa_fila", msgLimite)
                        .commit()
                    Log.w(TAG, msgLimite)
                }
                notificarEstadoAtualizado()
                agendarProcessamentoFila()
            }
            ACTION_SIM_AUTOMATICO -> {
                verificarNovoDia()
                val limite = preferencias.getInt("limite_diario_sim", 10).coerceIn(1, 100)
                val sim1 = preferencias.getInt("sim1_usados", 0)
                val sim2 = preferencias.getInt("sim2_usados", 0)
                val haSimDisponivel = sim1 < limite || sim2 < limite

                if (haSimDisponivel) {
                    preferencias.edit()
                        .putBoolean("modo_sim_manual", false)
                        .putBoolean("fila_pausada", false)
                        .putString("tipo_pausa_fila", "")
                        .putString("motivo_pausa_fila", "")
                        .putInt("falhas_recuperaveis_consecutivas", 0)
                        .commit()
                    Log.i(TAG, "Modo automático ativado; fila retomada.")
                } else {
                    val msgLimite = "Limite diário ($limite) atingido no SIM 1 e no SIM 2"
                    preferencias.edit()
                        .putBoolean("modo_sim_manual", false)
                        .putBoolean("fila_pausada", true)
                        .putString("tipo_pausa_fila", "LIMITE_DIARIO")
                        .putString("motivo_pausa_fila", msgLimite)
                        .commit()
                    Log.w(TAG, msgLimite)
                }
                notificarEstadoAtualizado()
                agendarProcessamentoFila()
            }
            ACTION_INICIAR,
            ACTION_PROCESSAR_FILA,
            null -> {
                agendarProcessamentoFila()
            }
        }

        return START_STICKY
    }

    private fun agendarProcessamentoFila(atrasoMs: Long = DEBOUNCE_FILA_MS) {
        handler.removeCallbacks(runnableProcessarFila)
        handler.postDelayed(runnableProcessarFila, atrasoMs)
    }

    private fun agendarWatchdog() {
        handler.removeCallbacks(watchdogUssd)
        handler.postDelayed(watchdogUssd, TIMEOUT_USSD_MS)
    }

    private fun cancelarWatchdog() {
        handler.removeCallbacks(watchdogUssd)
    }

    private fun notificarEstadoAtualizado() {
        val intent = Intent(ACTION_ESTADO_ATUALIZADO).apply {
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }

    private fun normalizarDigitos(valor: String): String {
        val dig = valor.filter { it.isDigit() }
        return if (dig.length == 12 && dig.startsWith("258")) dig.removePrefix("258") else dig
    }

    private fun jaFoiProcessado(id: String): Boolean {
        if (id.isBlank()) return false
        val ultimoId = (preferencias.getString("ultimo_pedido_processado_id", "") ?: "").trim()
        if (id == ultimoId) return true

        val listaBruta = preferencias.getString("ids_pedidos_processados", "") ?: ""
        if (listaBruta.isBlank()) return false
        return listaBruta.split(",").any { it.trim() == id }
    }

    private fun registarIdProcessado(id: String) {
        if (id.isBlank()) return
        val atualBruta = preferencias.getString("ids_pedidos_processados", "") ?: ""
        val lista = atualBruta.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() && it != id }
            .toMutableList()
        lista.add(0, id)
        while (lista.size > MAX_IDS_HISTORICO_DEDUP) {
            lista.removeAt(lista.lastIndex)
        }
        preferencias.edit()
            .putString("ultimo_pedido_processado_id", id)
            .putString("ids_pedidos_processados", lista.joinToString(","))
            .commit()
    }

    private fun obterValorRealSemInventar(pedido: JSONObject, megas: Int): Int {
        val camposPossiveis = listOf("valor", "valor_venda", "valorVenda", "preco", "montante")
        for (campo in camposPossiveis) {
            if (pedido.has(campo)) {
                val valNum = pedido.optInt(campo, -1)
                if (valNum > 0) return valNum
                val valDouble = pedido.optDouble(campo, -1.0)
                if (!valDouble.isNaN() && valDouble > 0.0) return valDouble.toInt()
            }
        }

        // Formato esperado de tabela_pacotes: entradas no formato "preco:mb" (separadas por vírgula, ponto e vírgula ou linha)
        val tabelaBruta = (preferencias.getString("tabela_pacotes", "") ?: "").trim()
        if (tabelaBruta.isNotBlank() && megas > 0) {
            val entradas = tabelaBruta.split(',', ';', '\n')
            for (entradaRaw in entradas) {
                val entrada = entradaRaw.trim()
                if (entrada.isBlank() || !entrada.contains(':')) continue
                val partes = entrada.split(':')
                if (partes.size == 2) {
                    val preco = partes[0].trim().toIntOrNull()
                    val mbPacote = partes[1].trim().toIntOrNull()
                    if (preco != null && preco > 0 && mbPacote == megas) {
                        return preco
                    }
                }
            }
        }

        return 0
    }

    private fun parseAssinaturaValidada(
        assinatura: String,
        numeroPedido: String,
        megasPedido: Int
    ): Pair<String, Int>? {
        val limpa = assinatura.trim()
        if (limpa.isBlank()) return null

        val idxTraco = limpa.lastIndexOf('-')
        if (idxTraco <= 0 || idxTraco >= limpa.length - 1) return null

        val numeroAss = normalizarDigitos(limpa.substring(0, idxTraco))
        val megasAss = limpa.substring(idxTraco + 1).trim().toIntOrNull() ?: return null

        val numeroPedNorm = normalizarDigitos(numeroPedido)
        if (numeroAss.isBlank() || numeroPedNorm.isBlank() || numeroAss != numeroPedNorm) {
            return null
        }

        if (megasAss <= 0 || megasPedido <= 0 || megasAss != megasPedido) {
            return null
        }

        return numeroAss to megasAss
    }

    private fun finalizarPedidoEContinuar() {
        val bruto = preferencias.getString("pedido_em_curso", "") ?: ""
        if (bruto.isBlank()) {
            cancelarWatchdog()
            Log.i(TAG, "Não existe pedido pendente de finalização.")
            ussdPedidoPrefs.edit().putBoolean("ativo", false).commit()
            notificarEstadoAtualizado()
            agendarProcessamentoFila()
            return
        }

        val pedido = try {
            JSONObject(bruto)
        } catch (e: Exception) {
            cancelarWatchdog()
            Log.e(TAG, "Erro ao recuperar pedido em curso.", e)
            preferencias.edit().remove("pedido_em_curso").commit()
            ussdPedidoPrefs.edit().putBoolean("ativo", false).commit()
            agendarProcessamentoFila()
            return
        }

        val id = pedido.optString("id").trim()
        val numero = pedido.optString("numero").trim()
        val megas = pedido.optInt("megas", 0)
        val hora = pedido.optString("hora").trim()
        val origemRemota = pedido.optString("origemRemota").trim()

        val idSessaoAtiva = (ussdPedidoPrefs.getString("id", "") ?: "").trim()
        val tsSessaoAtiva = ussdPedidoPrefs.getLong("timestamp", 0L)
        val sessaoCorresponde = id.isNotBlank() &&
            idSessaoAtiva.isNotBlank() &&
            id == idSessaoAtiva &&
            tsSessaoAtiva > 0L

        val estado = (debugPrefs.getString("ultimo_estado_ussd", "") ?: "").trim()
        val resultado = (debugPrefs.getString("ultimo_resultado", "") ?: "").trim()
        val assinatura = (debugPrefs.getString("ultima_assinatura", "") ?: "").trim()
        val sessaoDebugId = (debugPrefs.getString("sessao_id", "") ?: "").trim()
        val tsDebugInicio = debugPrefs.getLong("sessao_inicio_ms", 0L)
        val sim = ussdPedidoPrefs.getInt("sim", 1).coerceIn(1, 2)

        val horaAtual = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val agora = System.currentTimeMillis()
        val debugCorresponde = sessaoDebugId.isNotBlank() &&
            sessaoDebugId == id &&
            tsDebugInicio > 0L &&
            tsDebugInicio == tsSessaoAtiva &&
            (agora - tsSessaoAtiva) in 0..DURACAO_MAXIMA_SESSAO_MS

        val sucessoBruto = sessaoCorresponde &&
            debugCorresponde &&
            estado == "CONCLUIDO"

        val assinaturaConfirmada = if (sucessoBruto) {
            parseAssinaturaValidada(assinatura, numero, megas)
        } else {
            null
        }

        val sucessoConfirmado = assinaturaConfirmada != null
        val divergenciaSessao = (!sessaoCorresponde || !debugCorresponde) &&
            estado in setOf("CONCLUIDO", "FALHOU", "INCERTO", "ENCERRADO_TIMEOUT", "PROCESSADO")

        val falhaExplicita = divergenciaSessao ||
            estado in setOf(
                "SEM_CONFIRMACAO_SUCESSO",
                "INCERTO_OU_FALHA",
                "ENCERRADO_TIMEOUT",
                "FALHOU",
                "INCERTO"
            ) || (estado == "CONCLUIDO" && !sucessoConfirmado)

        if (!sucessoConfirmado && !falhaExplicita) {
            Log.w(TAG, "Estado USSD ainda é '$estado' para o pedido $id; watchdog mantém-se ativo.")
            return
        }

        cancelarWatchdog()

        val jaContabilizado = jaFoiProcessado(id)
        var deveEnviarStatus = false
        var codigoStatus = ""

        if (divergenciaSessao) {
            Log.w(
                TAG,
                "Divergência de sessão no pedido $id (sessaoId=$idSessaoAtiva, debugId=$sessaoDebugId, ts=$tsSessaoAtiva). Marcado como INCERTO sem apagar dados de diagnóstico."
            )
            debugPrefs.edit()
                .putString("ultimo_erro_ussd", "Divergência de ID/timestamp da sessão para pedido $id; marcado como INCERTO")
                .commit()

            if (!jaContabilizado) {
                val valorReal = obterValorRealSemInventar(pedido, megas)
                guardarLinhaHistorico(
                    numero,
                    megas,
                    valorReal,
                    hora.ifBlank { horaAtual },
                    "SIM $sim",
                    "Incerto"
                )
                registarIdProcessado(id)
                deveEnviarStatus = true
                codigoStatus = "INCERTO"
            }
        } else if (sucessoConfirmado && assinaturaConfirmada != null) {
            val (numeroFinal, megasFinal) = assinaturaConfirmada

            if (!jaContabilizado) {
                val valorReal = obterValorRealSemInventar(pedido, megasFinal)

                guardarLinhaHistorico(
                    numeroFinal,
                    megasFinal,
                    valorReal,
                    hora.ifBlank { horaAtual },
                    "SIM $sim",
                    "Entregue"
                )

                verificarNovoDia()

                val limite = preferencias.getInt("limite_diario_sim", 10).coerceIn(1, 100)
                val chaveContador = if (sim == 1) "sim1_usados" else "sim2_usados"
                val novoContador = preferencias.getInt(chaveContador, 0) + 1

                val modoManual = preferencias.getBoolean("modo_sim_manual", false)
                val proximoSimSugerido = if (!modoManual && novoContador >= limite) {
                    if (sim == 1) 2 else 1
                } else {
                    sim
                }

                preferencias.edit()
                    .putInt(chaveContador, novoContador)
                    .putInt("sim_selecionado", proximoSimSugerido)
                    .putInt("falhas_recuperaveis_consecutivas", 0)
                    .commit()

                registarIdProcessado(id)
                deveEnviarStatus = true
                codigoStatus = "CONCLUIDO"
            }
        } else if (!jaContabilizado) {
            val chaveFalha = "$id|$estado|$numero|$megas|$resultado"
            val ultimaChaveFalha = preferencias.getString("ultima_chave_falha_ussd", "") ?: ""

            if (chaveFalha != ultimaChaveFalha) {
                val statusFinal = if (
                    estado == "INCERTO_OU_FALHA" ||
                    estado == "INCERTO" ||
                    (estado == "CONCLUIDO" && !sucessoConfirmado)
                ) {
                    "Incerto"
                } else {
                    "Falhou"
                }

                val valorReal = obterValorRealSemInventar(pedido, megas)

                guardarLinhaHistorico(
                    numero,
                    megas,
                    valorReal,
                    hora.ifBlank { horaAtual },
                    "SIM $sim",
                    statusFinal
                )

                preferencias.edit()
                    .putString("ultima_chave_falha_ussd", chaveFalha)
                    .commit()

                registarIdProcessado(id)
                deveEnviarStatus = true
                codigoStatus = if (statusFinal == "Incerto") "INCERTO" else "FALHOU"
            }
        }

        if (
            deveEnviarStatus &&
            id.isNotBlank() &&
            origemRemota.isNotBlank() &&
            getSharedPreferences("nguiraze_sms_sync", Context.MODE_PRIVATE)
                .getBoolean("enviar_dados_auto", true)
        ) {
            enviarSmsSyncServico(
                "NGSYNC|STATUS|$id|$numero|$megas|$codigoStatus",
                origemRemota
            )
        }

        preferencias.edit()
            .remove("pedido_em_curso")
            .commit()

        ussdPedidoPrefs.edit()
            .putBoolean("ativo", false)
            .remove("id")
            .remove("numero")
            .remove("megas")
            .commit()

        debugPrefs.edit()
            .putString("ultimo_estado_ussd", "PROCESSADO")
            .putString("ultima_assinatura", "")
            .putLong("hora_ultima_assinatura", 0L)
            .commit()

        Log.i(TAG, "Pedido finalizado: $numero - estadoOriginal=$estado confirmado=$sucessoConfirmado")
        notificarEstadoAtualizado()
        agendarProcessamentoFila(800L)
    }

    private fun guardarLinhaHistorico(
        numero: String,
        megas: Int,
        valor: Int,
        hora: String,
        simInfo: String,
        status: String
    ) {
        val dataHoje = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val custoMomento = preferencias.getFloat("custo_por_gb", 15f).toDouble()
        val linha = "$numero|$megas|$valor|$hora|$simInfo|$status|$dataHoje|$custoMomento"

        val antigo = preferencias.getString("historico_transferencias", "") ?: ""
        val novo = if (antigo.isBlank()) linha else "$linha\n$antigo"

        preferencias.edit()
            .putString("historico_transferencias", novo)
            .commit()
    }

    private fun enviarSmsSyncServico(mensagem: String, destinoOverride: String) {
        val prefs = getSharedPreferences("nguiraze_sms_sync", Context.MODE_PRIVATE)
        val bruto = destinoOverride.ifBlank {
            prefs.getString("numero_outro_telemovel", "") ?: ""
        }

        val digitos = bruto.filter { it.isDigit() }
        val destino = if (digitos.length == 12 && digitos.startsWith("258")) {
            digitos.removePrefix("258")
        } else {
            digitos
        }

        if (destino.length < 9) {
            prefs.edit().putBoolean("erro_sync", true).apply()
            return
        }

        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("erro_sync", true).apply()
            Log.e(TAG, "Sem permissão para enviar SMS de sincronização.")
            return
        }

        try {
            val smsManager = getSystemService(SmsManager::class.java)
            smsManager.sendTextMessage(destino, null, mensagem, null, null)

            val total = prefs.getInt("sms_total_enviados", 0) + 1
            prefs.edit()
                .putInt("sms_total_enviados", total)
                .putLong("ultima_sync", System.currentTimeMillis())
                .putBoolean("erro_sync", false)
                .apply()
        } catch (e: Exception) {
            prefs.edit().putBoolean("erro_sync", true).apply()
            Log.e(TAG, "Falha ao enviar SMS de sincronização.", e)
        }
    }

    // ============================================================
    // ROTAÇÃO -> SIM 1 (ATÉ LIMITE) -> SIM 2 (ATÉ LIMITE) / MODO MANUAL
    // ============================================================

    private fun resolverSimParaExecutar(sim1: Int, sim2: Int, limite: Int): Int? {
        val modoManual = preferencias.getBoolean("modo_sim_manual", false)
        val escolhido = preferencias.getInt("sim_manual", 1).coerceIn(1, 2)

        Log.i(
            TAG,
            "RESOLVER SIM -> manual=$modoManual escolhido=$escolhido sim1=$sim1 sim2=$sim2 limite=$limite"
        )

        if (modoManual) {
            val usadosEscolhido = if (escolhido == 1) sim1 else sim2
            if (usadosEscolhido < limite) {
                preferencias.edit()
                    .putInt("sim_selecionado", escolhido)
                    .putString("tipo_pausa_fila", "")
                    .putString("motivo_pausa_fila", "")
                    .commit()
                return escolhido
            }
            val avisoLimite = "Limite diário ($limite) atingido no SIM $escolhido selecionado manualmente"
            Log.w(TAG, avisoLimite)
            preferencias.edit()
                .putBoolean("fila_pausada", true)
                .putString("tipo_pausa_fila", "LIMITE_DIARIO")
                .putString("motivo_pausa_fila", avisoLimite)
                .commit()
            debugPrefs.edit()
                .putString("ultimo_erro_ussd", avisoLimite)
                .commit()
            return null
        }

        val simAutomatico = when {
            sim1 < limite -> 1
            sim2 < limite -> 2
            else -> null
        }

        if (simAutomatico != null) {
            preferencias.edit()
                .putInt("sim_selecionado", simAutomatico)
                .putString("tipo_pausa_fila", "")
                .putString("motivo_pausa_fila", "")
                .commit()
        } else {
            val avisoAmbos = "Limite diário ($limite) atingido no SIM 1 e no SIM 2"
            preferencias.edit()
                .putBoolean("fila_pausada", true)
                .putString("tipo_pausa_fila", "LIMITE_DIARIO")
                .putString("motivo_pausa_fila", avisoAmbos)
                .commit()
        }

        return simAutomatico
    }

    @Synchronized
    private fun processarProximaFilaInterno() {
        if (processandoFila) {
            Log.i(TAG, "Já a processar a fila. A ignorar chamada duplicada.")
            return
        }

        processandoFila = true
        try {
            verificarNovoDia()

            if (!preferencias.getBoolean("executor_local_ativo", true)) {
                Log.i(TAG, "Executor local desligado.")
                return
            }

            if (preferencias.getBoolean("fila_pausada", false)) {
                val tipoPausa = preferencias.getString("tipo_pausa_fila", "") ?: ""
                val motivo = preferencias.getString("motivo_pausa_fila", "") ?: ""
                Log.i(TAG, "Fila pausada (tipo=$tipoPausa motivo=$motivo).")
                return
            }

            val pedidoAtivo = preferencias.getString("pedido_em_curso", "") ?: ""
            if (pedidoAtivo.isNotBlank()) {
                Log.i(TAG, "Já existe um pedido em curso.")
                return
            }

            if (ussdPedidoPrefs.getBoolean("ativo", false)) {
                Log.i(TAG, "Já existe uma sessão USSD ativa.")
                return
            }

            if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                Log.e(TAG, "Permissão CALL_PHONE não concedida.")
                debugPrefs.edit()
                    .putString("ultimo_erro_ussd", "Permissão CALL_PHONE em falta para iniciar *162#")
                    .commit()
                return
            }

            val limite = preferencias.getInt("limite_diario_sim", 10).coerceIn(1, 100)
            val sim1 = preferencias.getInt("sim1_usados", 0)
            val sim2 = preferencias.getInt("sim2_usados", 0)

            val sim = resolverSimParaExecutar(sim1, sim2, limite)
            if (sim == null) {
                Log.i(TAG, "Sem SIM disponível para executar no momento.")
                notificarEstadoAtualizado()
                return
            }

            val filaBruta = preferencias.getString("fila_pedidos", "") ?: ""
            if (filaBruta.isBlank()) {
                Log.i(TAG, "Fila vazia.")
                return
            }

            val fila = try {
                JSONArray(filaBruta)
            } catch (e: Exception) {
                Log.e(TAG, "Erro ao ler fila.", e)
                return
            }

            if (fila.length() == 0) return

            val item = fila.optJSONObject(0) ?: return
            val id = item.optString("id").trim()
            val numero = item.optString("numero").trim()
            val megas = item.optInt("megas", 0)
            val hora = item.optString("hora").trim()
            val origemRemota = item.optString("origemRemota").trim()

            if (id.isBlank() || numero.isBlank() || megas <= 0) {
                Log.e(TAG, "Pedido inválido. A remover item inválido da fila.")
                val filaSemInvalido = JSONArray()
                for (i in 1 until fila.length()) {
                    filaSemInvalido.put(fila.getJSONObject(i))
                }
                preferencias.edit()
                    .putString("fila_pedidos", filaSemInvalido.toString())
                    .commit()
                notificarEstadoAtualizado()
                if (filaSemInvalido.length() > 0) {
                    agendarProcessamentoFila(200L)
                }
                return
            }

            if (jaFoiProcessado(id)) {
                Log.w(TAG, "Pedido antigo ou já processado ($id) ignorado da fila.")
                val filaSemDuplicado = JSONArray()
                for (i in 1 until fila.length()) {
                    filaSemDuplicado.put(fila.getJSONObject(i))
                }
                preferencias.edit()
                    .putString("fila_pedidos", filaSemDuplicado.toString())
                    .commit()
                notificarEstadoAtualizado()
                if (filaSemDuplicado.length() > 0) {
                    agendarProcessamentoFila(200L)
                }
                return
            }

            val pedidoJson = JSONObject(item.toString()).apply {
                put("id", id)
                put("numero", numero)
                put("megas", megas)
                put("hora", hora)
                put("origemRemota", origemRemota)
            }

            val novaFila = JSONArray()
            for (i in 1 until fila.length()) {
                novaFila.put(fila.getJSONObject(i))
            }

            val tsInicio = System.currentTimeMillis()

            preferencias.edit()
                .putString("fila_pedidos", novaFila.toString())
                .putString("pedido_em_curso", pedidoJson.toString())
                .putInt("sim_selecionado", sim)
                .commit()

            ussdPedidoPrefs.edit()
                .putBoolean("ativo", true)
                .putString("id", id)
                .putString("numero", numero)
                .putInt("megas", megas)
                .putInt("sim", sim)
                .putInt("passo_sessao", 1)
                .putLong("timestamp", tsInicio)
                .commit()

            debugPrefs.edit()
                .putString("sessao_id", id)
                .putLong("sessao_inicio_ms", tsInicio)
                .putString("ultimo_estado_ussd", "EM_CURSO")
                .putString("ultima_assinatura", "")
                .putLong("hora_ultima_assinatura", 0L)
                .putString("ultimo_resultado", "")
                .putString("ultimo_erro_ussd", "A iniciar *162# no SIM $sim")
                .commit()

            val modoManual = preferencias.getBoolean("modo_sim_manual", false)
            Log.i(TAG, "A iniciar pedido ($id): $numero, $megas MB, SIM $sim (manual=$modoManual).")

            notificarEstadoAtualizado()
            iniciarUssd("*162#", sim, pedidoJson, novaFila)
        } finally {
            processandoFila = false
        }
    }

    private fun acordarEcraSeNecessario() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isInteractive) {
                @Suppress("DEPRECATION")
                val wl = pm.newWakeLock(
                    PowerManager.FULL_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                    "NGUIRAZE_NET:WakeUssd"
                )
                wl.acquire(5_000L)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Não foi possível acordar o ecrã automaticamente", e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun obterPhoneAccountHandle(slotSim: Int): PhoneAccountHandle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Log.e(TAG, "Seleção direta do SIM por PhoneAccountHandle requer Android 8.0 (API 26) ou superior.")
            return null
        }

        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Sem permissão READ_PHONE_STATE.")
            return null
        }

        return try {
            val subscriptionManager = getSystemService(SubscriptionManager::class.java)
            val telecomManager = getSystemService(TelecomManager::class.java)
            if (subscriptionManager == null || telecomManager == null) {
                Log.e(TAG, "SubscriptionManager ou TelecomManager indisponível.")
                return null
            }

            val indiceSlot = slotSim - 1
            if (indiceSlot !in 0..1) {
                Log.e(TAG, "Slot SIM inválido: $slotSim")
                return null
            }

            val subscription = subscriptionManager.getActiveSubscriptionInfoForSimSlotIndex(indiceSlot)
                ?: subscriptionManager.activeSubscriptionInfoList.orEmpty()
                    .firstOrNull { it.simSlotIndex == indiceSlot }

            if (subscription == null || subscription.simSlotIndex != indiceSlot) {
                Log.e(TAG, "Nenhuma subscrição SIM ativa no slot $slotSim (indiceSlot=$indiceSlot).")
                return null
            }

            val subIdEsperado = subscription.subscriptionId
            if (subIdEsperado == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                Log.e(TAG, "SubscriptionId inválido para o slot SIM $slotSim.")
                return null
            }

            val contas = telecomManager.callCapablePhoneAccounts
            if (contas.isEmpty()) {
                Log.e(TAG, "Nenhuma conta telefónica capaz de chamada disponível para SIM $slotSim.")
                return null
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val telephonyManager = getSystemService(TelephonyManager::class.java) ?: return null
                val porSubId = contas.firstOrNull { handle ->
                    try {
                        val telefoneConta = telephonyManager.createForPhoneAccountHandle(handle)
                        telefoneConta.subscriptionId == subIdEsperado
                    } catch (_: Exception) {
                        false
                    }
                }
                if (porSubId != null) {
                    return porSubId
                }
            }

            val subIdStr = subIdEsperado.toString()
            val porIdExato = contas.firstOrNull { handle ->
                val idConta = handle.id?.trim().orEmpty()
                idConta.isNotEmpty() && idConta == subIdStr
            }

            if (porIdExato != null) {
                return porIdExato
            }

            Log.e(TAG, "Não foi possível confirmar correspondência inequívoca de subscriptionId=$subIdEsperado para SIM $slotSim.")
            null
        } catch (e: SecurityException) {
            Log.e(TAG, "Erro de permissão ao aceder às subscrições/contas telefónicas para SIM $slotSim.", e)
            null
        } catch (e: Exception) {
            Log.e(TAG, "Erro ao identificar o SIM $slotSim.", e)
            null
        }
    }

    private fun iniciarUssd(
        codigoUssd: String,
        slotSim: Int,
        pedidoJson: JSONObject,
        filaRestante: JSONArray
    ) {
        val idPedido = pedidoJson.optString("id").trim()

        fun restaurarPedidoNaFila(motivoErro: String) {
            cancelarWatchdog()

            val filaAtual = try {
                val bruto = preferencias.getString("fila_pedidos", "") ?: ""
                if (bruto.isBlank()) JSONArray() else JSONArray(bruto)
            } catch (_: Exception) {
                JSONArray()
            }

            val vistos = mutableSetOf<String>()
            val filaRestaurada = JSONArray()

            fun adicionarSeUnico(obj: JSONObject?) {
                if (obj == null) return
                val itemId = obj.optString("id").trim()
                if (itemId.isNotBlank() && !jaFoiProcessado(itemId) && vistos.add(itemId)) {
                    filaRestaurada.put(obj)
                }
            }

            adicionarSeUnico(pedidoJson)
            for (i in 0 until filaRestante.length()) {
                adicionarSeUnico(filaRestante.optJSONObject(i))
            }
            for (i in 0 until filaAtual.length()) {
                adicionarSeUnico(filaAtual.optJSONObject(i))
            }

            val falhasAtuais = preferencias.getInt("falhas_recuperaveis_consecutivas", 0) + 1
            val pausarPorFalhas = falhasAtuais >= MAX_FALHAS_RECUPERAVEIS_CONSECUTIVAS

            val editorPrefs = preferencias.edit()
                .putString("fila_pedidos", filaRestaurada.toString())
                .remove("pedido_em_curso")
                .putInt("falhas_recuperaveis_consecutivas", falhasAtuais)

            if (pausarPorFalhas) {
                editorPrefs
                    .putBoolean("fila_pausada", true)
                    .putString("tipo_pausa_fila", "FALHAS_CONSECUTIVAS")
                    .putString("motivo_pausa_fila", "$motivoErro após $falhasAtuais falhas consecutivas")
            }
            editorPrefs.commit()

            ussdPedidoPrefs.edit()
                .putBoolean("ativo", false)
                .remove("id")
                .remove("numero")
                .remove("megas")
                .commit()

            debugPrefs.edit()
                .putString("sessao_id", idPedido)
                .putString("ultima_assinatura", "")
                .putLong("hora_ultima_assinatura", 0L)
                .putString("ultimo_estado_ussd", "FALHOU")
                .putString("ultimo_resultado", motivoErro)
                .putString(
                    "ultimo_erro_ussd",
                    if (pausarPorFalhas) {
                        "$motivoErro · Fila pausada após $falhasAtuais falhas consecutivas"
                    } else {
                        "$motivoErro · Pedido devolvido à fila sem duplicar"
                    }
                )
                .commit()

            notificarEstadoAtualizado()

            if (!pausarPorFalhas && filaRestaurada.length() > 0 && preferencias.getBoolean("executor_local_ativo", true)) {
                agendarProcessamentoFila(1_500L)
            }
        }

        val phoneAccount = obterPhoneAccountHandle(slotSim)
        if (phoneAccount == null) {
            Log.e(TAG, "Não foi possível identificar o SIM $slotSim de forma segura. Pedido devolvido à fila.")
            restaurarPedidoNaFila("SIM $slotSim indisponível ou sem correspondência confirmada")
            return
        }

        try {
            acordarEcraSeNecessario()
            agendarWatchdog()

            val uri = Uri.parse("tel:" + Uri.encode(codigoUssd))
            val telecomManager = getSystemService(TelecomManager::class.java)
                ?: throw IllegalStateException("TelecomManager indisponível")
            val extras = Bundle().apply {
                putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, phoneAccount)
            }

            telecomManager.placeCall(uri, extras)
            Log.i(TAG, "USSD iniciado com conta telefónica do SIM $slotSim via placeCall.")
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar USSD pelo SIM $slotSim.", e)
            restaurarPedidoNaFila("Falha ao disparar *162# no SIM $slotSim")
        }
    }

    private fun verificarNovoDia() {
        val hoje = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val dataGuardada = preferencias.getString("data_contadores", "") ?: ""

        if (dataGuardada != hoje) {
            val tipoPausa = preferencias.getString("tipo_pausa_fila", "") ?: ""
            val editor = preferencias.edit()
                .putInt("sim1_usados", 0)
                .putInt("sim2_usados", 0)
                .putString("data_contadores", hoje)
                .putInt("falhas_recuperaveis_consecutivas", 0)

            if (tipoPausa == "LIMITE_DIARIO") {
                editor
                    .putBoolean("fila_pausada", false)
                    .putString("tipo_pausa_fila", "")
                    .putString("motivo_pausa_fila", "")
            }
            editor.commit()

            Log.i(TAG, "Contadores diários reiniciados para $hoje.")
        }
    }

    private fun registarReceptor() {
        if (receptorRegistado) return

        val filtro = IntentFilter().apply {
            addAction(ACTION_NOVO_PEDIDO)
            addAction(ACTION_USSD_TERMINADO)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(novoPedidoReceiver, filtro, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(novoPedidoReceiver, filtro)
        }

        receptorRegistado = true
    }

    private fun criarCanalNotificacao() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(
                CHANNEL_ID,
                "Executor NGUIRAZE NET",
                NotificationManager.IMPORTANCE_LOW
            )
            val gestor = getSystemService(NotificationManager::class.java)
            gestor.createNotificationChannel(canal)
        }
    }

    override fun onDestroy() {
        cancelarWatchdog()
        handler.removeCallbacks(runnableProcessarFila)
        if (receptorRegistado) {
            unregisterReceiver(novoPedidoReceiver)
            receptorRegistado = false
        }
        Log.i(TAG, "Serviço encerrado.")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
