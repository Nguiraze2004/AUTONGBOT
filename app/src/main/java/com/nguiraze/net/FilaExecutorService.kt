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
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
        const val ACTION_CONSULTAR_SIM = "com.nguiraze.net.CONSULTAR_SIM"
        const val EXTRA_TIPO_CONSULTA = "extra_tipo_consulta"

        const val EXTRA_SIM = "extra_sim"
        const val EXTRA_PEDIDO_ID = "extra_pedido_id"
        const val EXTRA_ESTADO_USSD = "extra_estado_ussd"

        private const val TAG = "NGUIRAZE_FILA"
        private const val CHANNEL_ID = "nguiraze_executor"
        private const val NOTIFICATION_ID = 2001

        private const val TIMEOUT_USSD_MS = 80_000L
        private const val INTERVALO_SYNC_INTERNET_MS = 4_000L
    }

    private val preferencias by lazy {
        getSharedPreferences("nguiraze_net_dados", Context.MODE_PRIVATE)
    }

    private val ussdPedidoPrefs by lazy {
        getSharedPreferences("ussd_pedido_ativo", Context.MODE_PRIVATE)
    }

    private val consultaSimPrefs by lazy {
        getSharedPreferences("nguiraze_sim_consultas", Context.MODE_PRIVATE)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var receptorRegistado = false
    private var aFinalizarPedido = false
    private var ultimoHeartbeatMs = 0L

    // ============================================================
    // LOOP DE SINCRONIZAÇÃO POR INTERNET (CENTRAL & EXECUTORES)
    // ============================================================
    private val loopSyncInternet = object : Runnable {
        override fun run() {
            if (InternetSyncManager.internetAtiva(this@FilaExecutorService)) {
                if (AgentClusterManager.isExecutor(this@FilaExecutorService)) {
                    verificarNovoDia()

                    val agora = System.currentTimeMillis()
                    if (agora - ultimoHeartbeatMs >= 12_000L) {
                        ultimoHeartbeatMs = agora
                        val s1 = preferencias.getInt("sim1_usados", 0)
                        val s2 = preferencias.getInt("sim2_usados", 0)
                        val filaBruta = preferencias.getString("fila_pedidos", "") ?: ""
                        val tamFila = try {
                            if (filaBruta.isBlank()) 0 else JSONArray(filaBruta).length()
                        } catch (_: Exception) {
                            0
                        }
                        val emCurso = !preferencias.getString("pedido_em_curso", "").isNullOrBlank()
                        InternetSyncManager.publicarHeartbeatExecutor(
                            context = this@FilaExecutorService,
                            sim1Usados = s1,
                            sim2Usados = s2,
                            filaTamanho = tamFila,
                            emExecucao = emCurso
                        )
                    }

                    InternetSyncManager.verificarPedidosInternetCellB(this@FilaExecutorService) { id, numeroCliente, megas, _, nomeCliente ->
                        if (pedidoJaFoiExecutado(id)) return@verificarPedidosInternetCellB

                        val filaBruta = preferencias.getString("fila_pedidos", "") ?: ""
                        val fila = try {
                            if (filaBruta.isBlank()) JSONArray() else JSONArray(filaBruta)
                        } catch (_: Exception) {
                            JSONArray()
                        }

                        val jaExiste = (0 until fila.length()).any { i ->
                            fila.optJSONObject(i)?.optString("id") == id
                        }

                        if (!jaExiste) {
                            val hora = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                            val item = JSONObject().apply {
                                put("id", id)
                                put("numero", numeroCliente)
                                put("megas", megas)
                                put("hora", hora)
                                put("origemRemota", "INTERNET")
                                put("nomeCliente", nomeCliente)
                            }
                            fila.put(item)
                            ligarEcraAoReceberPedido()
                        }

                        preferencias.edit()
                            .putString("fila_pedidos", fila.toString())
                            .commit()

                        handler.post {
                            notificarEstadoAtualizado()
                            processarProximaFila()
                        }
                    }
                } else {
                    InternetSyncManager.sincronizarCentralInternet(this@FilaExecutorService) {
                        handler.post {
                            notificarEstadoAtualizado()
                        }
                    }
                }
            }

            handler.postDelayed(this, INTERVALO_SYNC_INTERNET_MS)
        }
    }

    private val watchdogUssd = Runnable {
        val pedidoAtual = preferencias.getString("pedido_em_curso", "") ?: ""
        if (pedidoAtual.isBlank()) return@Runnable

        val idEmCurso = try {
            JSONObject(pedidoAtual).optString("id")
        } catch (_: Exception) {
            ""
        }

        if (idEmCurso.isBlank()) return@Runnable

        val debugPrefs = getSharedPreferences("ussd_debug", Context.MODE_PRIVATE)
        val estado = debugPrefs.getString("ultimo_estado_ussd", "") ?: ""
        val idResultado = debugPrefs.getString("ultimo_id_ussd", "") ?: ""

        val estadosFinais = listOf(
            "CONCLUIDO",
            "FALHOU",
            "INCERTO",
            "ENCERRADO_TIMEOUT"
        )

        if (idResultado == idEmCurso && estado in estadosFinais) {
            Log.i(TAG, "Watchdog encontrou resultado final do pedido $idEmCurso: $estado")
            finalizarPedidoEContinuar(idEmCurso)
            return@Runnable
        }

        Log.w(TAG, "Tempo limite atingido sem resultado final para $idEmCurso.")

        debugPrefs.edit()
            .putString("ultimo_id_ussd", idEmCurso)
            .putString("ultimo_estado_ussd", "INCERTO")
            .putString(
                "ultimo_resultado",
                "Tempo esgotado sem confirmação final da operadora"
            )
            .commit()

        finalizarPedidoEContinuar(idEmCurso)
    }

    // ============================================================
    // RECEBER AVISOS
    // ============================================================
    private val novoPedidoReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_NOVO_PEDIDO -> {
                    Log.i(TAG, "Novo pedido SMS recebido. A verificar fila.")
                    ligarEcraAoReceberPedido()
                    notificarEstadoAtualizado()
                    processarProximaFila()
                }

                ACTION_USSD_TERMINADO -> {
                    val idRecebido = intent.getStringExtra(EXTRA_PEDIDO_ID) ?: ""
                    Log.i(TAG, "USSD terminado (id=$idRecebido).")

                    cancelarWatchdog()

                    val limiteDiario = intent.getBooleanExtra(
                        "EXTRA_LIMITE_DIARIO_SIM",
                        false
                    )

                    if (limiteDiario) {
                        val brutoAtual = preferencias.getString("pedido_em_curso", "") ?: ""
                        val idAtual = try {
                            JSONObject(brutoAtual).optString("id")
                        } catch (e: Exception) {
                            ""
                        }

                        if (idRecebido.isNotBlank() && idRecebido == idAtual) {
                            val simAtingido = ussdPedidoPrefs.getInt("sim", 1).coerceIn(1, 2)

                            val chaveBloqueio = if (simAtingido == 1) {
                                "sim1_limite_operadora"
                            } else {
                                "sim2_limite_operadora"
                            }

                            preferencias.edit()
                                .putBoolean(chaveBloqueio, true)
                                .commit()

                            Log.w(TAG, "SIM $simAtingido bloqueado por limite diário da operadora.")
                        }
                    }

                    finalizarPedidoEContinuar(idRecebido)
                }
            }
        }
    }

    // ============================================================
    // INICIALIZAÇÃO
    // ============================================================

    override fun onCreate() {
        super.onCreate()
        criarCanalNotificacao()
        registarReceptor()
        handler.postDelayed(loopSyncInternet, 2_000L)
        Log.i(TAG, "Serviço criado.")
    }

    // ============================================================
    // COMANDOS DO SERVIÇO
    // ============================================================

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        if (intent?.action == ACTION_PARAR) {
            cancelarWatchdog()
            handler.removeCallbacks(loopSyncInternet)
            stopForeground(true)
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

        when (intent?.action) {
            ACTION_CONSULTAR_SIM -> {
                val sim = intent.getIntExtra(EXTRA_SIM, 1).coerceIn(1, 2)
                val tipo = intent.getStringExtra(EXTRA_TIPO_CONSULTA) ?: ""
                when (tipo) {
                    "numero" -> iniciarConsultaSim("*111#", sim, tipo)
                    "megas" -> iniciarConsultaSim("*100*03#", sim, tipo)
                    else -> Log.e(TAG, "Tipo de consulta inválido: $tipo")
                }
            }

                ACTION_DEFINIR_SIM_MANUAL -> {
                val simEscolhido = intent.getIntExtra(EXTRA_SIM, 1).coerceIn(1, 2)

                val editor = preferencias.edit()
                    .putBoolean("modo_sim_manual", true)
                    .putInt("sim_manual", simEscolhido)
                    .putInt("sim_selecionado", simEscolhido)

                if (simEscolhido == 1) {
                    editor.putBoolean("sim1_limite_operadora", false)
                    editor.putInt("sim1_usados", 0)
                } else {
                    editor.putBoolean("sim2_limite_operadora", false)
                    editor.putInt("sim2_usados", 0)
                }

                editor.commit()

                Log.i(TAG, "Modo manual ativado para SIM $simEscolhido. Bloqueio e contador repostos.")
                notificarEstadoAtualizado()
                processarProximaFila()
            }

            ACTION_INICIAR,
            ACTION_PROCESSAR_FILA,
            null -> {
                processarProximaFila()
            }
        }

        return START_STICKY
    }

    private fun agendarWatchdog() {
        handler.removeCallbacks(watchdogUssd)
        handler.postDelayed(watchdogUssd, TIMEOUT_USSD_MS)
    }

    private fun cancelarWatchdog() {
        handler.removeCallbacks(watchdogUssd)
    }

    private fun notificarEstadoAtualizado() {
        sendBroadcast(
            Intent(ACTION_ESTADO_ATUALIZADO).setPackage(packageName)
        )
    }

    @Suppress("DEPRECATION")
    private fun ligarEcraAoReceberPedido() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager

            val wakeLock = powerManager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "$packageName:NovoPedido"
            )

            wakeLock.acquire(8_000L)

            Log.i(TAG, "Ecrã ativado durante 8 segundos para novo pedido.")
        } catch (e: Exception) {
            Log.e(TAG, "Não foi possível ativar o ecrã.", e)
        }
    }

    // ============================================================
    // BLOQUEIO ANTI-DUPLICAÇÃO PERSISTENTE
    // ============================================================

    private fun pedidoJaFoiExecutado(id: String): Boolean {
        if (id.isBlank()) return false
        val set = preferencias.getStringSet("pedidos_executados_set", emptySet()) ?: emptySet()
        return id in set
    }

    private fun marcarPedidoComoExecutado(id: String) {
        if (id.isBlank()) return
        val atual = (preferencias.getStringSet("pedidos_executados_set", emptySet()) ?: emptySet()).toMutableSet()
        if (atual.size > 600) {
            val manter = atual.toList().takeLast(300).toMutableSet()
            manter.add(id)
            preferencias.edit().putStringSet("pedidos_executados_set", manter).commit()
        } else {
            atual.add(id)
            preferencias.edit().putStringSet("pedidos_executados_set", atual).commit()
        }
    }

    // ============================================================
    // FINALIZAR PEDIDO
    // ============================================================

    private fun finalizarPedidoEContinuar(idEvento: String = "") {
        if (aFinalizarPedido) {
            Log.w(TAG, "Finalização já em curso.")
            return
        }

        aFinalizarPedido = true

        try {
            cancelarWatchdog()

            val bruto = preferencias.getString("pedido_em_curso", "") ?: ""

            if (bruto.isBlank()) {
                ussdPedidoPrefs.edit().putBoolean("ativo", false).commit()
                notificarEstadoAtualizado()
                processarProximaFila()
                return
            }

            val pedido = try {
                JSONObject(bruto)
            } catch (e: Exception) {
                preferencias.edit().remove("pedido_em_curso").commit()
                ussdPedidoPrefs.edit().putBoolean("ativo", false).commit()
                notificarEstadoAtualizado()
                handler.postDelayed({ processarProximaFila() }, 500L)
                return
            }

            val id = pedido.optString("id")
            val numero = pedido.optString("numero")
            val megas = pedido.optInt("megas")
            val hora = pedido.optString("hora")
            val origemRemota = pedido.optString("origemRemota")
            val nomeCliente = pedido.optString("nomeCliente", "").trim()

            if (id.isBlank()) return

            if (idEvento.isNotBlank() && idEvento != id) {
                Log.w(TAG, "Evento id=$idEvento ignorado (atual=$id).")
                return
            }

            val debugPrefs = getSharedPreferences("ussd_debug", Context.MODE_PRIVATE)
            val estado = debugPrefs.getString("ultimo_estado_ussd", "") ?: ""
            val assinatura = debugPrefs.getString("ultima_assinatura", "") ?: ""
            val idConfirmado = debugPrefs.getString("ultimo_id_ussd", "") ?: ""

            val sim = ussdPedidoPrefs.getInt("sim", 1).coerceIn(1, 2)
            val saldoAntes = ussdPedidoPrefs.getInt("saldo_antes", -1)
            val meuAgente = AgentClusterManager.obterMeuAgenteId(this)
            val meuDevice = AgentClusterManager.obterDeviceId(this)

            val dataHoraAtual = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())

            fun limpar258(num: String): String {
                val d = num.filter { it.isDigit() }
                return if (d.length == 12 && d.startsWith("258")) d.removePrefix("258") else d
            }

            val numeroPedidoLimpo = limpar258(numero)
            val partesAssinatura = assinatura.split("-")

            val numeroConfirmadoBruto = partesAssinatura.getOrNull(0)?.filter { it.isDigit() } ?: ""
            val numeroConfirmadoLimpo =
                if (numeroConfirmadoBruto.isNotBlank()) limpar258(numeroConfirmadoBruto)
                else numeroPedidoLimpo

            val megasConfirmadosBruto = partesAssinatura.getOrNull(1)?.toIntOrNull() ?: 0
            val megasConfirmados = if (megasConfirmadosBruto > 0) megasConfirmadosBruto else megas

            val sucesso =
                estado == "CONCLUIDO" &&
                    (idConfirmado.isBlank() || idConfirmado == id) &&
                    numeroConfirmadoLimpo == numeroPedidoLimpo &&
                    megasConfirmados == megas &&
                    megas > 0 &&
                    numeroPedidoLimpo.isNotBlank()

            val falha =
                estado in listOf("ENCERRADO_TIMEOUT", "FALHOU", "INCERTO") &&
                    (idConfirmado.isBlank() || idConfirmado == id)

            if (!sucesso && !falha) {
                Log.w(TAG, "Resultado ainda não validado para $id. estado=$estado")
                return
            }

            var deveEnviarStatus = false
            var codigoStatus = ""
            var valorFinal = 0

            marcarPedidoComoExecutado(id)

            if (sucesso) {
                val numeroFinal = numeroConfirmadoLimpo.ifBlank { numero }
                val megasFinal = if (megasConfirmados > 0) megasConfirmados else megas

                valorFinal = when {
                    megasFinal <= 0 -> 0
                    megasFinal == 100 -> 10
                    else -> ((megasFinal / 100.0) * 10.0).toInt().coerceAtLeast(10)
                }

                guardarLinhaHistorico(
                    numero = numeroFinal,
                    megas = megasFinal,
                    valor = valorFinal,
                    hora = hora.ifBlank { dataHoraAtual },
                    simInfo = "SIM $sim",
                    status = "Entregue",
                    pedidoId = id,
                    agenteId = meuAgente,
                    deviceId = meuDevice,
                    saldoAntes = saldoAntes
                )

                verificarNovoDia()

                val limite = preferencias.getInt("limite_diario_sim", 10).coerceIn(1, 100)
                val chaveContador = if (sim == 1) "sim1_usados" else "sim2_usados"
                val novoContador = preferencias.getInt(chaveContador, 0) + 1

                val modoManual = preferencias.getBoolean("modo_sim_manual", false)
                val proximoSim = if (!modoManual && novoContador >= limite) {
                    if (sim == 1) 2 else 1
                } else {
                    sim
                }

                preferencias.edit()
                    .putInt(chaveContador, novoContador)
                    .putInt("sim_selecionado", proximoSim)
                    .commit()

                deveEnviarStatus = true
                codigoStatus = "CONCLUIDO"

            } else if (falha) {
                val statusFinal = if (estado == "INCERTO") "Incerto" else "Falhou"

                valorFinal = when {
                    megas <= 0 -> 0
                    megas == 100 -> 10
                    else -> ((megas / 100.0) * 10.0).toInt().coerceAtLeast(10)
                }

                guardarLinhaHistorico(
                    numero = numero,
                    megas = megas,
                    valor = valorFinal,
                    hora = hora.ifBlank { dataHoraAtual },
                    simInfo = "SIM $sim",
                    status = statusFinal,
                    pedidoId = id,
                    agenteId = meuAgente,
                    deviceId = meuDevice,
                    saldoAntes = saldoAntes
                )

                deveEnviarStatus = true
                codigoStatus = if (statusFinal == "Incerto") "INCERTO" else "FALHOU"
            }

            if (deveEnviarStatus) {
                anunciarResultadoVoz(id, numero, megas, codigoStatus, nomeCliente)
            }

            if (
                deveEnviarStatus &&
                origemRemota.isNotBlank() &&
                origemRemota != "INTERNET" &&
                getSharedPreferences("nguiraze_sms_sync", Context.MODE_PRIVATE)
                    .getBoolean("enviar_dados_auto", true)
            ) {
                enviarSmsSyncServico(
                    "NGSYNC|STATUS|$id|$numero|$megas|$codigoStatus|$meuAgente|$sim",
                    origemRemota
                )
            }

            if (deveEnviarStatus && InternetSyncManager.internetAtiva(this)) {
                InternetSyncManager.publicarStatusExecucaoDetalhado(
                    context = this,
                    id = id,
                    numero = numero,
                    megas = megas,
                    codigoStatus = codigoStatus,
                    simUsado = sim,
                    valorMt = valorFinal
                )
            }

            if (deveEnviarStatus && AgentClusterManager.isExecutor(this)) {
                val s1 = preferencias.getInt("sim1_usados", 0)
                val s2 = preferencias.getInt("sim2_usados", 0)
                InternetSyncManager.publicarHeartbeatExecutor(
                    context = this,
                    sim1Usados = s1,
                    sim2Usados = s2,
                    filaTamanho = 0,
                    emExecucao = false
                )
            }

            preferencias.edit().remove("pedido_em_curso").commit()
            ussdPedidoPrefs.edit().putBoolean("ativo", false).commit()
            debugPrefs.edit().putString("ultimo_estado_ussd", "PROCESSADO").commit()

            Log.i(TAG, "Pedido finalizado ($id): $numero - $estado")
            notificarEstadoAtualizado()

            handler.postDelayed({ processarProximaFila() }, 300L)

        } finally {
            aFinalizarPedido = false
        }
    }

    // ============================================================
    // ANÚNCIOS DE VOZ (NOME + NÚMERO + MEGAS)
    // ============================================================

    private fun anunciarResultadoVoz(
        id: String,
        numero: String,
        megas: Int,
        estado: String,
        nomeCliente: String = ""
    ) {
        val prefs = getSharedPreferences("nguiraze_voz_config", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("voz_ativa", true)) return
        if (id.isBlank()) return

        val chaveAnuncio = "voz_anunciado_$id"
        if (preferencias.getBoolean(chaveAnuncio, false)) return
        if (!preferencias.edit().putBoolean(chaveAnuncio, true).commit()) return

        val identificacaoCliente = if (nomeCliente.isNotBlank()) {
            "$nomeCliente, número $numero"
        } else {
            numero
        }

        val modeloMensagem = when (estado) {
            "CONCLUIDO" -> prefs.getString(
                "voz_concluido",
                "Transferência concluída! {nome}, {megas} megabytes enviados."
            )
            "INCERTO" -> prefs.getString(
                "voz_incerto",
                "Transferência incerta para {nome}."
            )
            "ENCERRADO_TIMEOUT" -> prefs.getString(
                "voz_timeout",
                "Tempo de confirmação esgotado para {nome}."
            )
            "FALHOU" -> prefs.getString(
                "voz_falhou",
                "Transferência falhou para {nome}."
            )
            else -> null
        } ?: return

        val mensagem = modeloMensagem
            .replace("{megas}", megas.toString())
            .replace("{nome}", nomeCliente.ifBlank { numero })
            .replace("{numero}", identificacaoCliente)

        if (mensagem.isBlank()) return

        val velocidade = prefs.getString("voz_velocidade", "1.0")?.toFloatOrNull() ?: 1.0f
        val tipoVoz = prefs.getString("voz_tipo", "masculina") ?: "masculina"
        val volume = prefs.getInt("voz_volume", 80).coerceIn(0, 100) / 100f
        val repeticoes = prefs.getInt("voz_repeticao", 1).coerceIn(1, 2)

        lateinit var motor: TextToSpeech

        motor = TextToSpeech(this) { status ->
            if (status != TextToSpeech.SUCCESS) {
                Log.e(TAG, "Não foi possível iniciar a voz.")
                return@TextToSpeech
            }

            val idioma = motor.setLanguage(Locale("pt", "PT"))
            if (idioma == TextToSpeech.LANG_MISSING_DATA || idioma == TextToSpeech.LANG_NOT_SUPPORTED) {
                motor.setLanguage(Locale("pt", "BR"))
            }

            motor.setSpeechRate(velocidade.coerceIn(0.5f, 2f))
            motor.setPitch(if (tipoVoz == "feminina") 1.15f else 0.90f)

            motor.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == "voz_final_$id") motor.shutdown()
                    }
                    override fun onError(utteranceId: String?) {
                        motor.shutdown()
                    }
                }
            )

            val parametros = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
            }

            for (i in 1..repeticoes) {
                val fila = if (i == 1) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                val identificador = if (i == repeticoes) "voz_final_$id" else "voz_${id}_$i"
                motor.speak(mensagem, fila, Bundle(parametros), identificador)
            }
        }
    }

    private fun anunciarInicioVoz(
        id: String,
        numero: String,
        megas: Int,
        nomeCliente: String = ""
    ) {
        val prefs = getSharedPreferences("nguiraze_voz_config", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("voz_ativa", true)) return
        if (!prefs.getBoolean("voz_inicio_ativa", true)) return
        if (id.isBlank()) return

        val chave = "voz_inicio_anunciado_$id"
        if (preferencias.getBoolean(chave, false)) return
        if (!preferencias.edit().putBoolean(chave, true).commit()) return

        val identificacaoCliente = if (nomeCliente.isNotBlank()) {
            "$nomeCliente, número $numero"
        } else {
            numero
        }

        val mensagem = (
            prefs.getString(
                "voz_inicio",
                "A enviar {megas} megabytes para {nome}."
            ) ?: "A enviar {megas} megabytes para {nome}."
        )
            .replace("{megas}", megas.toString())
            .replace("{nome}", nomeCliente.ifBlank { numero })
            .replace("{numero}", identificacaoCliente)

        val velocidade = (prefs.getString("voz_velocidade", "1.0")?.toFloatOrNull() ?: 1.0f).coerceIn(0.5f, 2f)
        val tipoVoz = prefs.getString("voz_tipo", "masculina") ?: "masculina"
        val volume = prefs.getInt("voz_volume", 80).coerceIn(0, 100) / 100f
        val repeticoes = prefs.getInt("voz_repeticao", 1).coerceIn(1, 2)

        lateinit var motor: TextToSpeech

        motor = TextToSpeech(this) { status ->
            if (status != TextToSpeech.SUCCESS) {
                Log.e(TAG, "Erro ao iniciar anúncio de envio.")
                return@TextToSpeech
            }

            val idioma = motor.setLanguage(Locale("pt", "PT"))
            if (idioma == TextToSpeech.LANG_MISSING_DATA || idioma == TextToSpeech.LANG_NOT_SUPPORTED) {
                motor.setLanguage(Locale("pt", "BR"))
            }

            motor.setSpeechRate(velocidade)
            motor.setPitch(if (tipoVoz == "feminina") 1.15f else 0.90f)

            motor.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == "inicio_final_$id") motor.shutdown()
                    }
                    override fun onError(utteranceId: String?) {
                        motor.shutdown()
                    }
                }
            )

            for (i in 1..repeticoes) {
                val parametros = Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
                }
                val fila = if (i == 1) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                val identificador = if (i == repeticoes) "inicio_final_$id" else "inicio_${id}_$i"
                motor.speak(mensagem, fila, parametros, identificador)
            }
        }
    }

    // ============================================================
    // HISTÓRICO (GESTOR CENTRALIZADO)
    // ============================================================

    private fun guardarLinhaHistorico(
        numero: String,
        megas: Int,
        valor: Int,
        hora: String,
        simInfo: String,
        status: String,
        pedidoId: String = "",
        agenteId: String = "",
        deviceId: String = "",
        saldoAntes: Int = -1
    ) {
        HistoricoManager.guardar(
            context = this,
            numero = numero,
            megas = megas,
            valor = valor,
            hora = hora,
            simInfo = simInfo,
            status = status,
            pedidoId = pedidoId,
            agenteId = agenteId,
            deviceId = deviceId,
            saldoAntes = saldoAntes
        )
    }

    // ============================================================
    // SINCRONIZAÇÃO SMS
    // ============================================================

    private fun enviarSmsSyncServico(
        mensagem: String,
        destinoOverride: String
    ) {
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
    // ESCOLHA DO SIM (REGRA ESTRITA MANUAL vs AUTOMÁTICO)
    // ============================================================

    private fun resolverSimParaExecutar(
        sim1: Int,
        sim2: Int,
        limite: Int
    ): Int? {
        verificarNovoDia()

        val modoManual = preferencias.getBoolean("modo_sim_manual", false)
        val escolhido = preferencias.getInt("sim_manual", 1).coerceIn(1, 2)

        val sim1Bloqueado = preferencias.getBoolean("sim1_limite_operadora", false)
        val sim2Bloqueado = preferencias.getBoolean("sim2_limite_operadora", false)

        if (modoManual) {
            val usadosEscolhido = if (escolhido == 1) sim1 else sim2
            val bloqueado = if (escolhido == 1) sim1Bloqueado else sim2Bloqueado

            if (usadosEscolhido < limite && !bloqueado) {
                preferencias.edit().putInt("sim_selecionado", escolhido).commit()
                return escolhido
            }

            preferencias.edit().putBoolean("modo_sim_manual", false).commit()
        }

        val simAutomatico = when {
            sim1 < limite && !sim1Bloqueado -> 1
            sim2 < limite && !sim2Bloqueado -> 2
            else -> null
        }

        if (simAutomatico != null) {
            preferencias.edit().putInt("sim_selecionado", simAutomatico).commit()
        }

        return simAutomatico
    }

    // ============================================================
    // PROCESSAR FILA
    // ============================================================

    private fun processarProximaFila() {
        if (!preferencias.getBoolean("executor_local_ativo", true)) return
        if (preferencias.getBoolean("fila_pausada", false)) return

        val pedidoAtivo = preferencias.getString("pedido_em_curso", "") ?: ""
        if (pedidoAtivo.isNotBlank()) return
        if (ussdPedidoPrefs.getBoolean("ativo", false)) return

        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Permissão CALL_PHONE não concedida.")
            return
        }

        verificarNovoDia()

        val limite = preferencias.getInt("limite_diario_sim", 10).coerceIn(1, 100)
        val sim1 = preferencias.getInt("sim1_usados", 0)
        val sim2 = preferencias.getInt("sim2_usados", 0)

        val sim = resolverSimParaExecutar(sim1, sim2, limite) ?: return

        val filaBruta = preferencias.getString("fila_pedidos", "") ?: ""
        if (filaBruta.isBlank()) return

        val fila = try {
            JSONArray(filaBruta)
        } catch (e: Exception) {
            Log.e(TAG, "Erro ao ler fila.", e)
            return
        }

        if (fila.length() == 0) return

        val item = fila.optJSONObject(0) ?: return
        val id = item.optString("id")
        val numero = item.optString("numero")
        val megas = item.optInt("megas")
        val hora = item.optString("hora")
        val origemRemota = item.optString("origemRemota")
        val nomeCliente = item.optString("nomeCliente", "").trim()

        if (id.isBlank() || numero.isBlank() || megas <= 0) {
            val filaSemInvalido = JSONArray()
            for (i in 1 until fila.length()) {
                filaSemInvalido.put(fila.getJSONObject(i))
            }
            preferencias.edit().putString("fila_pedidos", filaSemInvalido.toString()).commit()
            notificarEstadoAtualizado()
            if (filaSemInvalido.length() > 0) {
                handler.postDelayed({ processarProximaFila() }, 300L)
            }
            return
        }

        if (pedidoJaFoiExecutado(id)) {
            Log.w(TAG, "Pedido $id já foi executado anteriormente. Removido da fila sem repetir.")
            val filaLimpa = JSONArray()
            for (i in 1 until fila.length()) {
                filaLimpa.put(fila.getJSONObject(i))
            }
            preferencias.edit().putString("fila_pedidos", filaLimpa.toString()).commit()
            notificarEstadoAtualizado()
            if (filaLimpa.length() > 0) {
                handler.postDelayed({ processarProximaFila() }, 200L)
            }
            return
        }

        marcarPedidoComoExecutado(id)

        val pedidoJson = JSONObject().apply {
            put("id", id)
            put("numero", numero)
            put("megas", megas)
            put("hora", hora)
            put("origemRemota", origemRemota)
            put("nomeCliente", nomeCliente)
        }

        val novaFila = JSONArray()
        for (i in 1 until fila.length()) {
            novaFila.put(fila.getJSONObject(i))
        }

        preferencias.edit()
            .putString("fila_pedidos", novaFila.toString())
            .putString("pedido_em_curso", pedidoJson.toString())
            .putInt("sim_selecionado", sim)
            .commit()

        val saldoAntes = -1

        ussdPedidoPrefs.edit()
            .putBoolean("ativo", true)
            .putString("id", id)
            .putString("numero", numero)
            .putInt("megas", megas)
            .putInt("sim", sim)
            .putInt("saldo_antes", saldoAntes)
            .putLong("timestamp", System.currentTimeMillis())
            .commit()

        val debugPrefs = getSharedPreferences("ussd_debug", Context.MODE_PRIVATE)
        debugPrefs.edit()
            .putString("ultimo_estado_ussd", "")
            .putString("ultima_assinatura", "")
            .putString("ultimo_resultado", "")
            .putString("ultimo_id_ussd", "")
            .commit()

        notificarEstadoAtualizado()
        anunciarInicioVoz(id, numero, megas, nomeCliente)
        iniciarUssd("*162#", sim, pedidoJson, novaFila)
    }

    // ============================================================
    // INICIAR CONSULTA INDEPENDENTE DOS SIMs
    // ============================================================

    @SuppressLint("MissingPermission")
    private fun iniciarConsultaSim(
        codigoUssd: String,
        slotSim: Int,
        tipo: String
    ) {
        val phoneAccount = obterPhoneAccountHandle(slotSim)
        if (phoneAccount == null) {
            consultaSimPrefs.edit()
                .putBoolean("ativo", false)
                .putString("estado", "SIM_NAO_IDENTIFICADO")
                .apply()
            return
        }

        val idConsulta = "${slotSim}_${tipo}_${System.nanoTime()}"
        consultaSimPrefs.edit()
            .putBoolean("ativo", true)
            .putString("id", idConsulta)
            .putString("tipo", tipo)
            .putInt("sim", slotSim)
            .putLong("timestamp", System.currentTimeMillis())
            .putInt("passo", 0)
            .putString("estado", "INICIANDO")
            .apply()

        try {
            acordarEcraSeNecessario()
            val uri = Uri.parse("tel:" + Uri.encode(codigoUssd))
            val telecomManager = getSystemService(TelecomManager::class.java)
            val extras = Bundle().apply {
                putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, phoneAccount)
            }
            telecomManager.placeCall(uri, extras)
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar consulta pelo SIM $slotSim.", e)
            consultaSimPrefs.edit()
                .putBoolean("ativo", false)
                .putString("estado", "ERRO_AO_INICIAR")
                .apply()
        }
    }

    // ============================================================
    // INICIAR USSD
    // ============================================================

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
            Log.w(TAG, "Não foi possível acordar o ecrã.", e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun obterPhoneAccountHandle(slotSim: Int): PhoneAccountHandle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return null
        }

        return try {
            val subscriptionManager = getSystemService(SubscriptionManager::class.java)
            val telecomManager = getSystemService(TelecomManager::class.java)
            val telephonyManager = getSystemService(TelephonyManager::class.java)

            val indiceSlot = slotSim - 1
            val subscription = subscriptionManager
                .getActiveSubscriptionInfoForSimSlotIndex(indiceSlot)
                ?: subscriptionManager.activeSubscriptionInfoList
                    ?.firstOrNull { it.simSlotIndex == indiceSlot }
                ?: return null

            val contas = telecomManager.callCapablePhoneAccounts
            var contaEncontrada = contas.firstOrNull { handle ->
                try {
                    val telefone = telephonyManager?.createForPhoneAccountHandle(handle) ?: return@firstOrNull false
                    telefone.subscriptionId == subscription.subscriptionId
                } catch (_: Exception) {
                    false
                }
            }

            if (contaEncontrada == null) {
                contaEncontrada = contas.firstOrNull { handle ->
                    val conta = try { telecomManager.getPhoneAccount(handle) } catch (_: Exception) { null }
                    val idConta = handle.id ?: ""
                    val icc = subscription.iccId ?: ""
                    val subId = subscription.subscriptionId.toString()

                    (icc.length >= 4 && idConta.contains(icc.takeLast(4))) ||
                        idConta.contains(subId) ||
                        (icc.isNotBlank() && conta?.subscriptionAddress?.encodedSchemeSpecificPart == icc)
                }
            }

            if (contaEncontrada == null && contas.size > indiceSlot) {
                contaEncontrada = contas[indiceSlot]
            }

            contaEncontrada
        } catch (e: Exception) {
            Log.e(TAG, "Erro ao identificar SIM $slotSim.", e)
            null
        }
    }

    private fun iniciarUssd(
        codigoUssd: String,
        slotSim: Int,
        pedidoJson: JSONObject,
        filaRestante: JSONArray
    ) {
        fun restaurarPedidoNaFila() {
            val filaRestaurada = JSONArray().apply {
                put(pedidoJson)
                for (i in 0 until filaRestante.length()) {
                    put(filaRestante.getJSONObject(i))
                }
            }
            preferencias.edit()
                .putString("fila_pedidos", filaRestaurada.toString())
                .remove("pedido_em_curso")
                .commit()

            ussdPedidoPrefs.edit().putBoolean("ativo", false).commit()
            cancelarWatchdog()
            notificarEstadoAtualizado()
        }

        val phoneAccount = obterPhoneAccountHandle(slotSim)
        if (phoneAccount == null) {
            restaurarPedidoNaFila()
            return
        }

        try {
            acordarEcraSeNecessario()
            agendarWatchdog()
            val uri = Uri.parse("tel:" + Uri.encode(codigoUssd))
            val telecomManager = getSystemService(TelecomManager::class.java)
            val extras = Bundle().apply {
                putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, phoneAccount)
            }
            telecomManager.placeCall(uri, extras)
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar USSD pelo SIM $slotSim.", e)
            restaurarPedidoNaFila()
        }
    }

    // ============================================================
    // NOVO DIA
    // ============================================================

    private fun verificarNovoDia() {
        val hoje = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val dataGuardada = preferencias.getString("data_contadores", "") ?: ""

        if (dataGuardada != hoje) {
            preferencias.edit()
                .putInt("sim1_usados", 0)
                .putInt("sim2_usados", 0)
                .putBoolean("sim1_limite_operadora", false)
                .putBoolean("sim2_limite_operadora", false)
                .putString("data_contadores", hoje)
                .commit()

            Log.i(TAG, "Novo dia: contadores reiniciados e limites dos SIMs libertados.")
        }
    }

    // ============================================================
    // RECEIVER
    // ============================================================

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

    // ============================================================
    // NOTIFICAÇÃO
    // ============================================================

    private fun criarCanalNotificacao() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(
                CHANNEL_ID,
                "Executor NGUIRAZE NET",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
        }
    }

    // ============================================================
    // DESTRUIÇÃO
    // ============================================================

    override fun onDestroy() {
        cancelarWatchdog()
        handler.removeCallbacks(loopSyncInternet)
        if (receptorRegistado) {
            unregisterReceiver(novoPedidoReceiver)
            receptorRegistado = false
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
