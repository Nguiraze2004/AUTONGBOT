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
        private const val TIMEOUT_USSD_MS = 25_000L
        private const val DEBOUNCE_FILA_MS = 400L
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

        val estadoAtual = debugPrefs.getString("ultimo_estado_ussd", "") ?: ""
        if (estadoAtual.isBlank() || estadoAtual == "EM_CURSO") {
            Log.w(TAG, "Timeout USSD atingido sem resposta terminal do *162#. A encerrar tentativa.")
            debugPrefs.edit()
                .putString("ultimo_estado_ussd", "ENCERRADO_TIMEOUT")
                .putString("ultimo_resultado", "Tempo esgotado ao abrir/ler *162#")
                .commit()
            finalizarPedidoEContinuar()
        }
    }

    private val novoPedidoReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_NOVO_PEDIDO -> {
                    Log.i(TAG, "Novo pedido SMS recebido. A verificar fila.")
                    notificarEstadoAtualizado()
                    agendarProcessamentoFila()
                }
                ACTION_USSD_TERMINADO -> {
                    Log.i(TAG, "USSD terminado. A finalizar pedido.")
                    cancelarWatchdog()
                    finalizarPedidoEContinuar()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        criarCanalNotificacao()
        registarReceptor()
        Log.i(TAG, "Serviço criado.")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PARAR) {
            cancelarWatchdog()
            handler.removeCallbacks(runnableProcessarFila)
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
            ACTION_DEFINIR_SIM_MANUAL -> {
                val simEscolhido = (intent.getIntExtra(EXTRA_SIM, 1)).coerceIn(1, 2)
                preferencias.edit()
                    .putBoolean("modo_sim_manual", true)
                    .putInt("sim_manual", simEscolhido)
                    .putInt("sim_selecionado", simEscolhido)
                    .commit()
                Log.i(TAG, "Modo manual ativado para SIM $simEscolhido.")
                notificarEstadoAtualizado()
                agendarProcessamentoFila()
            }
            ACTION_SIM_AUTOMATICO -> {
                preferencias.edit()
                    .putBoolean("modo_sim_manual", false)
                    .commit()
                Log.i(TAG, "Modo automático de SIM ativado.")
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

    private fun finalizarPedidoEContinuar() {
        cancelarWatchdog()

        val bruto = preferencias.getString("pedido_em_curso", "") ?: ""
        if (bruto.isBlank()) {
            Log.i(TAG, "Não existe pedido pendente de finalização.")
            ussdPedidoPrefs.edit().putBoolean("ativo", false).commit()
            notificarEstadoAtualizado()
            agendarProcessamentoFila()
            return
        }

        val pedido = try {
            JSONObject(bruto)
        } catch (e: Exception) {
            Log.e(TAG, "Erro ao recuperar pedido em curso.", e)
            preferencias.edit().remove("pedido_em_curso").commit()
            ussdPedidoPrefs.edit().putBoolean("ativo", false).commit()
            agendarProcessamentoFila()
            return
        }

        val id = pedido.optString("id")
        val numero = pedido.optString("numero")
        val megas = pedido.optInt("megas")
        val hora = pedido.optString("hora")
        val origemRemota = pedido.optString("origemRemota")

        val estado = debugPrefs.getString("ultimo_estado_ussd", "") ?: ""
        val resultado = debugPrefs.getString("ultimo_resultado", "") ?: ""
        val assinatura = debugPrefs.getString("ultima_assinatura", "") ?: ""
        val sim = ussdPedidoPrefs.getInt("sim", 1).coerceIn(1, 2)

        val horaAtual = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val sucesso = estado == "CONCLUIDO"
        val falha = estado in listOf(
            "SEM_CONFIRMACAO_SUCESSO",
            "INCERTO_OU_FALHA",
            "ENCERRADO_TIMEOUT",
            "FALHOU",
            "INCERTO"
        )

        if (!sucesso && !falha) {
            Log.w(TAG, "Estado USSD ainda não é terminal ($estado). A aguardar.")
            return
        }

        val ultimoPedidoProcessadoId = preferencias.getString("ultimo_pedido_processado_id", "") ?: ""
        val chaveFalha = "$id|$estado|$numero|$megas|$resultado"
        val ultimaChaveFalha = preferencias.getString("ultima_chave_falha_ussd", "") ?: ""

        var deveEnviarStatus = false
        var codigoStatus = ""

        if (sucesso) {
            val partes = assinatura.split("-")
            val numeroFinal = partes.getOrNull(0)?.takeIf { it.isNotBlank() } ?: numero
            val megasFinal = partes.getOrNull(1)?.toIntOrNull() ?: megas

            if (id.isNotBlank() && id != ultimoPedidoProcessadoId) {
                val valor = when {
                    megasFinal <= 0 -> 0
                    megasFinal == 100 -> 10
                    else -> ((megasFinal / 100.0) * 10.0).toInt().coerceAtLeast(10)
                }

                guardarLinhaHistorico(
                    numeroFinal,
                    megasFinal,
                    valor,
                    hora.ifBlank { horaAtual },
                    "SIM $sim",
                    "Entregue"
                )

                verificarNovoDia()

                val limite = preferencias.getInt("limite_diario_sim", 10).coerceIn(1, 100)
                val chaveContador = if (sim == 1) "sim1_usados" else "sim2_usados"
                val novoContador = preferencias.getInt(chaveContador, 0) + 1

                val proximoSimSugerido = if (novoContador >= limite) {
                    if (sim == 1) 2 else 1
                } else {
                    sim
                }

                preferencias.edit()
                    .putInt(chaveContador, novoContador)
                    .putInt("sim_selecionado", proximoSimSugerido)
                    .putString("ultimo_pedido_processado_id", id)
                    .commit()

                deveEnviarStatus = true
                codigoStatus = "CONCLUIDO"
            }
        } else if (falha && chaveFalha != ultimaChaveFalha) {
            val statusFinal = if (estado == "INCERTO_OU_FALHA" || estado == "INCERTO") {
                "Incerto"
            } else {
                "Falhou"
            }

            val valor = when {
                megas <= 0 -> 0
                megas == 100 -> 10
                else -> ((megas / 100.0) * 10.0).toInt().coerceAtLeast(10)
            }

            guardarLinhaHistorico(
                numero,
                megas,
                valor,
                hora.ifBlank { horaAtual },
                "SIM $sim",
                statusFinal
            )

            preferencias.edit()
                .putString("ultima_chave_falha_ussd", chaveFalha)
                .commit()

            deveEnviarStatus = true
            codigoStatus = if (statusFinal == "Incerto") "INCERTO" else "FALHOU"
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
            .commit()

        debugPrefs.edit()
            .putString("ultimo_estado_ussd", "PROCESSADO")
            .commit()

        Log.i(TAG, "Pedido finalizado: $numero - $estado")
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
    // ROTAÇÃO -> SIM 1 (ATÉ LIMITE) -> SIM 2 (ATÉ LIMITE)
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
                return escolhido
            }
            val outro = if (escolhido == 1) 2 else 1
            val usadosOutro = if (outro == 1) sim1 else sim2
            if (usadosOutro < limite) {
                preferencias.edit()
                    .putInt("sim_manual", outro)
                    .putInt("sim_selecionado", outro)
                    .commit()
                return outro
            }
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

    @Synchronized
    private fun processarProximaFilaInterno() {
        if (processandoFila) {
            Log.i(TAG, "Já a processar a fila. A ignorar chamada duplicada.")
            return
        }

        processandoFila = true
        try {
            if (!preferencias.getBoolean("executor_local_ativo", true)) {
                Log.i(TAG, "Executor local desligado.")
                return
            }

            if (preferencias.getBoolean("fila_pausada", false)) {
                Log.i(TAG, "Fila pausada.")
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
                return
            }

            verificarNovoDia()

            val limite = preferencias.getInt("limite_diario_sim", 10).coerceIn(1, 100)
            val sim1 = preferencias.getInt("sim1_usados", 0)
            val sim2 = preferencias.getInt("sim2_usados", 0)

            val sim = resolverSimParaExecutar(sim1, sim2, limite)
            if (sim == null) {
                Log.i(TAG, "Limite diário dos dois SIMs atingido.")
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
                    agendarProcessamentoFila(200L)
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

            val modoManual = preferencias.getBoolean("modo_sim_manual", false)
            Log.i(TAG, "A iniciar pedido: $numero, $megas MB, SIM $sim (manual=$modoManual).")

            debugPrefs.edit()
                .putString("ultimo_estado_ussd", "EM_CURSO")
                .putString("ultima_assinatura", "")
                .putString("ultimo_resultado", "")
                .putString("ultima_leitura", "")
                .commit()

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
            Log.e(TAG, "Seleção direta do SIM requer Android 8.0 ou superior.")
            return null
        }

        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Sem permissão READ_PHONE_STATE.")
            return null
        }

        return try {
            val subscriptionManager = getSystemService(SubscriptionManager::class.java)
            val telecomManager = getSystemService(TelecomManager::class.java)
            val telephonyManager = getSystemService(TelephonyManager::class.java)

            val indiceSlot = (slotSim - 1).coerceIn(0, 1)
            val ativas = subscriptionManager.activeSubscriptionInfoList.orEmpty()
                .sortedBy { it.simSlotIndex }

            val subscription = subscriptionManager
                .getActiveSubscriptionInfoForSimSlotIndex(indiceSlot)
                ?: ativas.firstOrNull { it.simSlotIndex == indiceSlot }
                ?: ativas.getOrNull(indiceSlot)

            val contas = telecomManager.callCapablePhoneAccounts
            if (contas.isEmpty()) {
                Log.e(TAG, "Nenhuma conta telefónica capaz de chamada encontrada para SIM $slotSim.")
                return null
            }

            if (subscription != null) {
                val porSubId = contas.firstOrNull { handle ->
                    try {
                        val telefone = telephonyManager?.createForPhoneAccountHandle(handle)
                        telefone?.subscriptionId == subscription.subscriptionId
                    } catch (_: Exception) {
                        false
                    }
                }
                if (porSubId != null) return porSubId

                val iccUltimos4 = subscription.iccId?.takeLast(4).orEmpty()
                val subIdStr = subscription.subscriptionId.toString()
                val porIdOuIcc = contas.firstOrNull { handle ->
                    val conta = try { telecomManager.getPhoneAccount(handle) } catch (_: Exception) { null }
                    val idConta = handle.id ?: ""
                    val icc = subscription.iccId ?: ""
                    (iccUltimos4.isNotEmpty() && idConta.contains(iccUltimos4)) ||
                        idConta.contains(subIdStr) ||
                        (icc.isNotEmpty() && conta?.subscriptionAddress?.encodedSchemeSpecificPart == icc)
                }
                if (porIdOuIcc != null) return porIdOuIcc
            }

            if (contas.size > indiceSlot) {
                contas[indiceSlot]
            } else {
                contas.lastOrNull()
            }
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
        fun restaurarPedidoNaFila() {
            val filaAtual = try {
                val bruto = preferencias.getString("fila_pedidos", "") ?: ""
                if (bruto.isBlank()) JSONArray() else JSONArray(bruto)
            } catch (_: Exception) {
                JSONArray()
            }

            val filaRestaurada = JSONArray().apply {
                put(pedidoJson)
                for (i in 0 until filaRestante.length()) {
                    put(filaRestante.getJSONObject(i))
                }
                for (i in 0 until filaAtual.length()) {
                    put(filaAtual.getJSONObject(i))
                }
            }

            preferencias.edit()
                .putString("fila_pedidos", filaRestaurada.toString())
                .remove("pedido_em_curso")
                .commit()

            ussdPedidoPrefs.edit()
                .putBoolean("ativo", false)
                .commit()

            debugPrefs.edit()
                .putString("ultimo_estado_ussd", "FALHOU")
                .putString("ultimo_resultado", "Falha ao abrir SIM $slotSim")
                .commit()

            cancelarWatchdog()
            notificarEstadoAtualizado()
        }

        val phoneAccount = obterPhoneAccountHandle(slotSim)
        if (phoneAccount == null) {
            Log.e(TAG, "Não foi possível identificar o SIM $slotSim. Pedido devolvido à fila.")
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
            Log.i(TAG, "USSD iniciado com conta telefónica do SIM $slotSim via placeCall.")
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar USSD pelo SIM $slotSim.", e)
            restaurarPedidoNaFila()
        }
    }

    private fun verificarNovoDia() {
        val hoje = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val dataGuardada = preferencias.getString("data_contadores", "") ?: ""

        if (dataGuardada != hoje) {
            preferencias.edit()
                .putInt("sim1_usados", 0)
                .putInt("sim2_usados", 0)
                .putString("data_contadores", hoje)
                .commit()

            Log.i(TAG, "Contadores diários reiniciados.")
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
