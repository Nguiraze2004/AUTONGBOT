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

        // A sessão de acessibilidade pode precisar de até 90 segundos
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

                    // 1. Publica heartbeat a cada ~12 segundos para a Central saber que este agente está ONLINE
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

                    // 2. Escuta apenas pedidos destinados a ESTE Agente (com reserva atómica)
                    InternetSyncManager.verificarPedidosInternetCellB(this@FilaExecutorService) { id, numeroCliente, megas, _ ->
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
                            }
                            fila.put(item)
                        }

                        // Não sobrescreve sim_selecionado: o executor escolhe localmente (manual ou automático)
                        preferencias.edit()
                            .putString("fila_pedidos", fila.toString())
                            .commit()

                        handler.post {
                            notificarEstadoAtualizado()
                            processarProximaFila()
                        }
                    }
                } else {
                    // MODO CENTRAL (CELL MÃE): sincroniza presença dos agentes e resultados concluídos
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
                    notificarEstadoAtualizado()
                    processarProximaFila()
                }

                ACTION_USSD_TERMINADO -> {
                    val idRecebido =
                        intent.getStringExtra(EXTRA_PEDIDO_ID) ?: ""

                    Log.i(TAG, "USSD terminado (id=$idRecebido).")
                    cancelarWatchdog()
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
                val sim =
                    intent.getIntExtra(EXTRA_SIM, 1).coerceIn(1, 2)

                val tipo =
                    intent.getStringExtra(EXTRA_TIPO_CONSULTA) ?: ""

                when (tipo) {
                    "numero" -> iniciarConsultaSim("*111#", sim, tipo)
                    "megas" -> iniciarConsultaSim("*100*03#", sim, tipo)

                    else -> {
                        Log.e(TAG, "Tipo de consulta inválido: $tipo")
                    }
                }
            }

            ACTION_DEFINIR_SIM_MANUAL -> {
                val simEscolhido =
                    intent.getIntExtra(EXTRA_SIM, 1).coerceIn(1, 2)

                preferencias.edit()
                    .putBoolean("modo_sim_manual", true)
                    .putInt("sim_manual", simEscolhido)
                    .putInt("sim_selecionado", simEscolhido)
                    .commit()

                Log.i(TAG, "Modo manual ativado para SIM $simEscolhido.")
                notificarEstadoAtualizado()
                processarProximaFila()
            }

            ACTION_SIM_AUTOMATICO -> {
                preferencias.edit()
                    .putBoolean("modo_sim_manual", false)
                    .commit()

                Log.i(TAG, "Modo automático de SIM ativado.")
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

            val bruto =
                preferencias.getString("pedido_em_curso", "") ?: ""

            if (bruto.isBlank()) {
                Log.i(TAG, "Não existe pedido pendente de finalização.")

                ussdPedidoPrefs.edit()
                    .putBoolean("ativo", false)
                    .commit()

                notificarEstadoAtualizado()
                processarProximaFila()
                return
            }

            val pedido = try {
                JSONObject(bruto)
            } catch (e: Exception) {
                Log.e(TAG, "Erro ao recuperar pedido em curso.", e)

                preferencias.edit()
                    .remove("pedido_em_curso")
                    .commit()

                ussdPedidoPrefs.edit()
                    .putBoolean("ativo", false)
                    .commit()

                notificarEstadoAtualizado()

                handler.postDelayed({
                    processarProximaFila()
                }, 500L)

                return
            }

            val id = pedido.optString("id")
            val numero = pedido.optString("numero")
            val megas = pedido.optInt("megas")
            val hora = pedido.optString("hora")
            val origemRemota = pedido.optString("origemRemota")

            if (id.isBlank()) {
                Log.e(TAG, "Pedido em curso sem ID. Não é possível confirmar.")
                return
            }

            if (idEvento.isNotBlank() && idEvento != id) {
                Log.w(
                    TAG,
                    "Evento de término id=$idEvento não corresponde ao pedido atual id=$id."
                )
                return
            }

            val debugPrefs = getSharedPreferences(
                "ussd_debug",
                Context.MODE_PRIVATE
            )

            val estado =
                debugPrefs.getString("ultimo_estado_ussd", "") ?: ""

            val resultado =
                debugPrefs.getString("ultimo_resultado", "") ?: ""

            val assinatura =
                debugPrefs.getString("ultima_assinatura", "") ?: ""

            val idConfirmado =
                debugPrefs.getString("ultimo_id_ussd", "") ?: ""

            val sim = ussdPedidoPrefs.getInt("sim", 1).coerceIn(1, 2)
            val meuAgente = AgentClusterManager.obterMeuAgenteId(this)
            val meuDevice = AgentClusterManager.obterDeviceId(this)

            val dataHoraAtual = SimpleDateFormat(
                "dd/MM HH:mm",
                Locale.getDefault()
            ).format(Date())

            fun limpar258(num: String): String {
                val d = num.filter { it.isDigit() }
                return if (d.length == 12 && d.startsWith("258")) d.removePrefix("258") else d
            }

            val numeroPedidoLimpo = limpar258(numero)
            val partesAssinatura = assinatura.split("-")

            val numeroConfirmadoBruto =
                partesAssinatura.getOrNull(0)?.filter { it.isDigit() } ?: ""
            val numeroConfirmadoLimpo =
                if (numeroConfirmadoBruto.isNotBlank()) limpar258(numeroConfirmadoBruto)
                else numeroPedidoLimpo

            val megasConfirmadosBruto =
                partesAssinatura.getOrNull(1)?.toIntOrNull() ?: 0
            val megasConfirmados =
                if (megasConfirmadosBruto > 0) megasConfirmadosBruto else megas

            val sucesso =
                estado == "CONCLUIDO" &&
                    (idConfirmado.isBlank() || idConfirmado == id) &&
                    numeroConfirmadoLimpo == numeroPedidoLimpo &&
                    megasConfirmados == megas &&
                    megas > 0 &&
                    numeroPedidoLimpo.isNotBlank()

            val falha =
                estado in listOf(
                    "ENCERRADO_TIMEOUT",
                    "FALHOU",
                    "INCERTO"
                ) && (idConfirmado.isBlank() || idConfirmado == id)

            if (!sucesso && !falha) {
                Log.w(
                    TAG,
                    "Resultado ainda não validado para $id. estado=$estado, idResultado=$idConfirmado"
                )
                return
            }

            val ultimoPedidoProcessadoId =
                preferencias.getString("ultimo_pedido_processado_id", "") ?: ""

            if (id == ultimoPedidoProcessadoId) {
                Log.w(TAG, "Pedido $id já foi processado. A evitar duplicação.")

                preferencias.edit()
                    .remove("pedido_em_curso")
                    .commit()

                ussdPedidoPrefs.edit()
                    .putBoolean("ativo", false)
                    .commit()

                notificarEstadoAtualizado()
                processarProximaFila()
                return
            }

            val chaveFalha = "$id|$estado|$numero|$megas|$resultado"
            val ultimaChaveFalha =
                preferencias.getString("ultima_chave_falha_ussd", "") ?: ""

            var deveEnviarStatus = false
            var codigoStatus = ""
            var valorFinal = 0

            if (sucesso) {
                val numeroFinal = numeroConfirmadoLimpo.ifBlank { numero }
                val megasFinal = if (megasConfirmados > 0) megasConfirmados else megas

                valorFinal = when {
                    megasFinal <= 0 -> 0
                    megasFinal == 100 -> 10
                    else -> ((megasFinal / 100.0) * 10.0)
                        .toInt().coerceAtLeast(10)
                }

                guardarLinhaHistorico(
                    numero = numeroFinal,
                    megas = megasFinal,
                    valor = valorFinal,
                    hora = hora.ifBlank { dataHoraAtual },
                    simInfo = "$meuAgente • SIM $sim",
                    status = "Entregue",
                    pedidoId = id,
                    agenteId = meuAgente,
                    deviceId = meuDevice
                )

                verificarNovoDia()

                val limite = preferencias
                    .getInt("limite_diario_sim", 10)
                    .coerceIn(1, 100)

                val chaveContador =
                    if (sim == 1) "sim1_usados" else "sim2_usados"

                val novoContador =
                    preferencias.getInt(chaveContador, 0) + 1

                val modoManual = preferencias.getBoolean("modo_sim_manual", false)
                val proximoSim = if (!modoManual && novoContador >= limite) {
                    if (sim == 1) 2 else 1
                } else {
                    sim
                }

                preferencias.edit()
                    .putInt(chaveContador, novoContador)
                    .putInt("sim_selecionado", proximoSim)
                    .putString("ultimo_pedido_processado_id", id)
                    .commit()

                deveEnviarStatus = true
                codigoStatus = "CONCLUIDO"

            } else if (falha && chaveFalha != ultimaChaveFalha) {

                val statusFinal =
                    if (estado == "INCERTO") "Incerto" else "Falhou"

                valorFinal = when {
                    megas <= 0 -> 0
                    megas == 100 -> 10
                    else -> ((megas / 100.0) * 10.0)
                        .toInt().coerceAtLeast(10)
                }

                guardarLinhaHistorico(
                    numero = numero,
                    megas = megas,
                    valor = valorFinal,
                    hora = hora.ifBlank { dataHoraAtual },
                    simInfo = "$meuAgente • SIM $sim",
                    status = statusFinal,
                    pedidoId = id,
                    agenteId = meuAgente,
                    deviceId = meuDevice
                )

                preferencias.edit()
                    .putString("ultima_chave_falha_ussd", chaveFalha)
                    .putString("ultimo_pedido_processado_id", id)
                    .commit()

                deveEnviarStatus = true
                codigoStatus =
                    if (statusFinal == "Incerto") "INCERTO" else "FALHOU"
            }

            // ANÚNCIO AUTOMÁTICO POR VOZ
            if (deveEnviarStatus) {
                anunciarResultadoVoz(
                    id,
                    numero,
                    megas,
                    codigoStatus
                )
            }

            // CANAL 1: RETORNO DE STATUS POR SMS (canal reserva / origem SMS)
            if (
                deveEnviarStatus &&
                origemRemota.isNotBlank() &&
                origemRemota != "INTERNET" &&
                getSharedPreferences(
                    "nguiraze_sms_sync",
                    Context.MODE_PRIVATE
                ).getBoolean("enviar_dados_auto", true)
            ) {
                enviarSmsSyncServico(
                    "NGSYNC|STATUS|$id|$numero|$megas|$codigoStatus|$meuAgente|$sim",
                    origemRemota
                )
            }

            // CANAL 2: RETORNO DE STATUS DETALHADO POR INTERNET (Firebase)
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

            // Atualiza heartbeat imediato após terminar o pedido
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

            preferencias.edit()
                .remove("pedido_em_curso")
                .commit()

            ussdPedidoPrefs.edit()
                .putBoolean("ativo", false)
                .commit()

            debugPrefs.edit()
                .putString("ultimo_estado_ussd", "PROCESSADO")
                .commit()

            Log.i(TAG, "Pedido finalizado ($id): $numero - $estado")

            notificarEstadoAtualizado()

            handler.postDelayed({
                processarProximaFila()
            }, 300L)

        } finally {
            aFinalizarPedido = false
        }
    }

    private fun anunciarResultadoVoz(
        id: String,
        numero: String,
        megas: Int,
        estado: String
    ) {
        val prefs = getSharedPreferences(
            "nguiraze_voz_config",
            Context.MODE_PRIVATE
        )

        if (!prefs.getBoolean("voz_ativa", true)) return
        if (id.isBlank()) return

        val chaveAnuncio = "voz_anunciado_$id"

        if (preferencias.getBoolean(chaveAnuncio, false)) return

        if (!preferencias.edit()
                .putBoolean(chaveAnuncio, true)
                .commit()
        ) return

        val modeloMensagem = when (estado) {
            "CONCLUIDO" -> prefs.getString(
                "voz_concluido",
                "Transferência concluída! Cliente {numero}, {megas} megabytes enviados."
            )

            "INCERTO" -> prefs.getString(
                "voz_incerto",
                "Transferência incerta para o cliente {numero}."
            )

            "ENCERRADO_TIMEOUT" -> prefs.getString(
                "voz_timeout",
                "Tempo de confirmação esgotado para o cliente {numero}."
            )

            "FALHOU" -> prefs.getString(
                "voz_falhou",
                "Transferência falhou para o cliente {numero}."
            )

            else -> null
        } ?: return

        val mensagem = modeloMensagem
            .replace("{numero}", numero)
            .replace("{megas}", megas.toString())

        if (mensagem.isBlank()) return

        val velocidade = prefs.getString(
            "voz_velocidade", "1.0"
        )?.toFloatOrNull() ?: 1.0f

        val tipoVoz = prefs.getString(
            "voz_tipo", "masculina"
        ) ?: "masculina"

        val volume = prefs.getInt(
            "voz_volume", 80
        ).coerceIn(0, 100) / 100f

        val repeticoes = prefs.getInt(
            "voz_repeticao", 1
        ).coerceIn(1, 2)

        lateinit var motor: TextToSpeech

        motor = TextToSpeech(this) { status ->
            if (status != TextToSpeech.SUCCESS) {
                Log.e(TAG, "Não foi possível iniciar a voz.")
                return@TextToSpeech
            }

            val idioma = motor.setLanguage(Locale("pt", "PT"))

            if (
                idioma == TextToSpeech.LANG_MISSING_DATA ||
                idioma == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                motor.setLanguage(Locale("pt", "BR"))
            }

            motor.setSpeechRate(velocidade.coerceIn(0.5f, 2f))
            motor.setPitch(
                if (tipoVoz == "feminina") 1.15f else 0.90f
            )

            motor.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == "voz_final_$id") {
                            motor.shutdown()
                        }
                    }

                    override fun onError(utteranceId: String?) {
                        motor.shutdown()
                    }
                }
            )

            val parametros = Bundle().apply {
                putFloat(
                    TextToSpeech.Engine.KEY_PARAM_VOLUME,
                    volume
                )
            }

            for (i in 1..repeticoes) {
                val fila = if (i == 1) {
                    TextToSpeech.QUEUE_FLUSH
                } else {
                    TextToSpeech.QUEUE_ADD
                }

                val identificador = if (i == repeticoes) {
                    "voz_final_$id"
                } else {
                    "voz_${id}_$i"
                }

                motor.speak(
                    mensagem,
                    fila,
                    Bundle(parametros),
                    identificador
                )
            }
        }
    }

    private fun anunciarInicioVoz(
        id: String,
        numero: String,
        megas: Int
    ) {
        val prefs = getSharedPreferences(
            "nguiraze_voz_config",
            Context.MODE_PRIVATE
        )

        if (!prefs.getBoolean("voz_ativa", true)) return
        if (!prefs.getBoolean("voz_inicio_ativa", true)) return
        if (id.isBlank()) return

        val chave = "voz_inicio_anunciado_$id"

        if (preferencias.getBoolean(chave, false)) return

        if (!preferencias.edit().putBoolean(chave, true).commit()) {
            return
        }

        val mensagem = (
            prefs.getString(
                "voz_inicio",
                "A enviar {megas} megabytes para o cliente {numero}."
            ) ?: "A enviar {megas} megabytes para o cliente {numero}."
        )
            .replace("{numero}", numero)
            .replace("{megas}", megas.toString())

        val velocidade = (
            prefs.getString("voz_velocidade", "1.0")?.toFloatOrNull()
                ?: 1.0f
        ).coerceIn(0.5f, 2f)

        val tipoVoz = prefs.getString(
            "voz_tipo", "masculina"
        ) ?: "masculina"

        val volume = prefs.getInt(
            "voz_volume", 80
        ).coerceIn(0, 100) / 100f

        val repeticoes = prefs.getInt(
            "voz_repeticao", 1
        ).coerceIn(1, 2)

        lateinit var motor: TextToSpeech

        motor = TextToSpeech(this) { status ->
            if (status != TextToSpeech.SUCCESS) {
                Log.e(TAG, "Erro ao iniciar anúncio de envio.")
                return@TextToSpeech
            }

            val idioma = motor.setLanguage(Locale("pt", "PT"))

            if (
                idioma == TextToSpeech.LANG_MISSING_DATA ||
                idioma == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                motor.setLanguage(Locale("pt", "BR"))
            }

            motor.setSpeechRate(velocidade)
            motor.setPitch(
                if (tipoVoz == "feminina") 1.15f else 0.90f
            )

            motor.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == "inicio_final_$id") {
                            motor.shutdown()
                        }
                    }

                    override fun onError(utteranceId: String?) {
                        motor.shutdown()
                    }
                }
            )

            for (i in 1..repeticoes) {
                val parametros = Bundle().apply {
                    putFloat(
                        TextToSpeech.Engine.KEY_PARAM_VOLUME,
                        volume
                    )
                }

                val fila = if (i == 1) {
                    TextToSpeech.QUEUE_FLUSH
                } else {
                    TextToSpeech.QUEUE_ADD
                }

                val identificador = if (i == repeticoes) {
                    "inicio_final_$id"
                } else {
                    "inicio_${id}_$i"
                }

                motor.speak(
                    mensagem,
                    fila,
                    parametros,
                    identificador
                )
            }
        }
    }

    // ============================================================
    // HISTÓRICO (COMPATÍVEL + CAMPOS MULTI-TELEFONE)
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
        deviceId: String = ""
    ) {
        val linha = "$numero|$megas|$valor|$hora|$simInfo|$status|$pedidoId|$agenteId|$deviceId"

        val antigo = preferencias.getString(
            "historico_transferencias",
            ""
        ) ?: ""

        val novo = if (antigo.isBlank()) linha else "$linha\n$antigo"

        preferencias.edit()
            .putString("historico_transferencias", novo)
            .commit()
    }

    // ============================================================
    // SINCRONIZAÇÃO SMS
    // ============================================================

    private fun enviarSmsSyncServico(
        mensagem: String,
        destinoOverride: String
    ) {
        val prefs = getSharedPreferences(
            "nguiraze_sms_sync",
            Context.MODE_PRIVATE
        )

        val bruto = destinoOverride.ifBlank {
            prefs.getString("numero_outro_telemovel", "") ?: ""
        }

        val digitos = bruto.filter { it.isDigit() }

        val destino = if (
            digitos.length == 12 && digitos.startsWith("258")
        ) {
            digitos.removePrefix("258")
        } else {
            digitos
        }

        if (destino.length < 9) {
            prefs.edit().putBoolean("erro_sync", true).apply()
            return
        }

        if (
            checkSelfPermission(Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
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
        val modoManual =
            preferencias.getBoolean("modo_sim_manual", false)

        val escolhido =
            preferencias.getInt("sim_manual", 1).coerceIn(1, 2)

        if (modoManual) {
            val usadosEscolhido =
                if (escolhido == 1) sim1 else sim2

            if (usadosEscolhido < limite) {
                preferencias.edit()
                    .putInt("sim_selecionado", escolhido)
                    .commit()
                return escolhido
            }
            // Regra Secção 5: No modo manual, se o SIM escolhido atingir o limite diário,
            // NÃO muda automaticamente para o outro SIM.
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
                .commit()
        }

        return simAutomatico
    }

    // ============================================================
    // PROCESSAR FILA
    // ============================================================

    private fun processarProximaFila() {
        if (!preferencias.getBoolean("executor_local_ativo", true)) {
            Log.i(TAG, "Executor local desligado.")
            return
        }

        if (preferencias.getBoolean("fila_pausada", false)) {
            Log.i(TAG, "Fila pausada.")
            return
        }

        val pedidoAtivo =
            preferencias.getString("pedido_em_curso", "") ?: ""

        if (pedidoAtivo.isNotBlank()) {
            Log.i(TAG, "Já existe um pedido em curso.")
            return
        }

        if (ussdPedidoPrefs.getBoolean("ativo", false)) {
            Log.i(TAG, "Já existe uma sessão USSD ativa.")
            return
        }

        if (
            checkSelfPermission(Manifest.permission.CALL_PHONE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "Permissão CALL_PHONE não concedida.")
            return
        }

        verificarNovoDia()

        val limite = preferencias
            .getInt("limite_diario_sim", 10)
            .coerceIn(1, 100)

        val sim1 = preferencias.getInt("sim1_usados", 0)
        val sim2 = preferencias.getInt("sim2_usados", 0)

        val sim = resolverSimParaExecutar(sim1, sim2, limite)

        if (sim == null) {
            Log.i(TAG, "Limite diário atingido para o SIM disponível.")
            return
        }

        val filaBruta =
            preferencias.getString("fila_pedidos", "") ?: ""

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

        val id = item.optString("id")
        val numero = item.optString("numero")
        val megas = item.optInt("megas")
        val hora = item.optString("hora")
        val origemRemota = item.optString("origemRemota")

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
                handler.postDelayed({ processarProximaFila() }, 300L)
            }

            return
        }

        val pedidoJson = JSONObject().apply {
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
            .putLong("timestamp", System.currentTimeMillis())
            .commit()

        val modoManual =
            preferencias.getBoolean("modo_sim_manual", false)

        Log.i(
            TAG,
            "A iniciar pedido ($id): $numero, $megas MB, SIM $sim (manual=$modoManual)."
        )

        val debugPrefs = getSharedPreferences(
            "ussd_debug",
            Context.MODE_PRIVATE
        )

        debugPrefs.edit()
            .putString("ultimo_estado_ussd", "")
            .putString("ultima_assinatura", "")
            .putString("ultimo_resultado", "")
            .putString("ultimo_id_ussd", "")
            .commit()

        notificarEstadoAtualizado()

        // ANÚNCIO DE INÍCIO DO ENVIO
        anunciarInicioVoz(id, numero, megas)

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
            Log.e(TAG, "Não foi possível identificar SIM $slotSim para consulta.")
            consultaSimPrefs.edit()
                .putBoolean("ativo", false)
                .putString("estado", "SIM_NAO_IDENTIFICADO")
                .apply()
            return
        }

        consultaSimPrefs.edit()
            .putBoolean("ativo", false)
            .putString("numero", "")
            .putString("estado", "PREPARANDO")
            .putInt("passo", 0)
            .apply()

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
                putParcelable(
                    TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE,
                    phoneAccount
                )
            }

            telecomManager.placeCall(uri, extras)

            Log.i(
                TAG,
                "Consulta $tipo iniciada pelo SIM $slotSim."
            )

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
    private fun obterPhoneAccountHandle(
        slotSim: Int
    ): PhoneAccountHandle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Log.e(TAG, "Seleção direta do SIM requer Android 8.0 ou superior.")
            return null
        }

        if (
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "Sem permissão READ_PHONE_STATE.")
            return null
        }

        return try {
            val subscriptionManager =
                getSystemService(SubscriptionManager::class.java)

            val telecomManager =
                getSystemService(TelecomManager::class.java)

            val telephonyManager =
                getSystemService(TelephonyManager::class.java)

            val indiceSlot = slotSim - 1

            val subscription = subscriptionManager
                .getActiveSubscriptionInfoForSimSlotIndex(indiceSlot)
                ?: subscriptionManager.activeSubscriptionInfoList
                    ?.firstOrNull { it.simSlotIndex == indiceSlot }

            if (subscription == null) {
                Log.e(TAG, "SIM $slotSim não encontrado ou inativo.")
                return null
            }

            Log.i(
                TAG,
                "SIM $slotSim: subId=${subscription.subscriptionId} carrier=${subscription.carrierName}"
            )

            val contas = telecomManager.callCapablePhoneAccounts

            var contaEncontrada = contas.firstOrNull { handle ->
                try {
                    val telefone = telephonyManager
                        ?.createForPhoneAccountHandle(handle)
                        ?: return@firstOrNull false

                    telefone.subscriptionId == subscription.subscriptionId
                } catch (_: Exception) {
                    false
                }
            }

            if (contaEncontrada == null) {
                Log.w(TAG, "A tentar identificar SIM $slotSim pelo ICC ID.")

                contaEncontrada = contas.firstOrNull { handle ->
                    val conta = try {
                        telecomManager.getPhoneAccount(handle)
                    } catch (_: Exception) {
                        null
                    }

                    val idConta = handle.id ?: ""
                    val icc = subscription.iccId ?: ""

                    idConta.contains(icc.takeLast(4)) ||
                        idConta.contains(subscription.subscriptionId.toString()) ||
                        conta?.subscriptionAddress
                            ?.encodedSchemeSpecificPart == icc
                }
            }

            if (contaEncontrada == null && contas.size > indiceSlot) {
                Log.w(TAG, "A usar conta pela ordem para SIM $slotSim.")
                contaEncontrada = contas[indiceSlot]
            }

            if (contaEncontrada == null) {
                Log.e(TAG, "Nenhuma conta corresponde ao SIM $slotSim.")
            } else {
                Log.i(TAG, "Conta identificada para SIM $slotSim: ${contaEncontrada.id}")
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

            ussdPedidoPrefs.edit()
                .putBoolean("ativo", false)
                .commit()

            cancelarWatchdog()
            notificarEstadoAtualizado()
        }

        val phoneAccount = obterPhoneAccountHandle(slotSim)

        if (phoneAccount == null) {
            Log.e(TAG, "Não foi possível identificar SIM $slotSim. Pedido devolvido à fila.")
            restaurarPedidoNaFila()
            return
        }

        try {
            acordarEcraSeNecessario()
            agendarWatchdog()

            val uri = Uri.parse("tel:" + Uri.encode(codigoUssd))
            val telecomManager = getSystemService(TelecomManager::class.java)

            val extras = Bundle().apply {
                putParcelable(
                    TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE,
                    phoneAccount
                )
            }

            telecomManager.placeCall(uri, extras)

            Log.i(TAG, "USSD iniciado pelo SIM $slotSim.")

        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar USSD pelo SIM $slotSim.", e)
            restaurarPedidoNaFila()
        }
    }

    // ============================================================
    // NOVO DIA
    // ============================================================

    private fun verificarNovoDia() {
        val hoje = SimpleDateFormat(
            "yyyy-MM-dd",
            Locale.getDefault()
        ).format(Date())

        val dataGuardada =
            preferencias.getString("data_contadores", "") ?: ""

        if (dataGuardada != hoje) {
            preferencias.edit()
                .putInt("sim1_usados", 0)
                .putInt("sim2_usados", 0)
                .putString("data_contadores", hoje)
                .commit()

            Log.i(TAG, "Contadores diários reiniciados.")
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
            registerReceiver(
                novoPedidoReceiver,
                filtro,
                Context.RECEIVER_NOT_EXPORTED
            )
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

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(canal)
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

        Log.i(TAG, "Serviço encerrado.")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
