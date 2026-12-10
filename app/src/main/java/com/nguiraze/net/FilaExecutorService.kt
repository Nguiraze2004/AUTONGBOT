
package com.nguiraze.net

import android.Manifest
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
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FilaExecutorService : Service() {

    companion object {
        const val ACTION_INICIAR =
            "com.nguiraze.net.INICIAR_FILA"

        const val ACTION_PARAR =
            "com.nguiraze.net.PARAR_FILA"

        const val ACTION_NOVO_PEDIDO =
            "com.nguiraze.net.NOVO_PEDIDO_SMS"

        const val ACTION_USSD_TERMINADO =
            "com.nguiraze.net.USSD_TERMINADO"

        const val ACTION_PROCESSAR_FILA =
            "com.nguiraze.net.PROCESSAR_FILA"

        private const val TAG = "NGUIRAZE_FILA"
        private const val CHANNEL_ID = "nguiraze_executor"
        private const val NOTIFICATION_ID = 2001
    }

    private val preferencias by lazy {
        getSharedPreferences(
            "nguiraze_net_dados",
            Context.MODE_PRIVATE
        )
    }

    private val ussdPedidoPrefs by lazy {
        getSharedPreferences(
            "ussd_pedido_ativo",
            Context.MODE_PRIVATE
        )
    }

    private var receptorRegistado = false

    // ============================================================
    // RECEBER AVISOS
    // ============================================================

    private val novoPedidoReceiver = object : BroadcastReceiver() {

        override fun onReceive(
            context: Context?,
            intent: Intent?
        ) {
            when (intent?.action) {

                ACTION_NOVO_PEDIDO -> {
                    Log.i(
                        TAG,
                        "Aviso de novo pedido SMS recebido."
                    )
                }

                ACTION_USSD_TERMINADO -> {
                    Log.i(
                        TAG,
                        "Aviso de USSD terminado recebido."
                    )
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
            stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }

        val notificacao = NotificationCompat.Builder(
            this,
            CHANNEL_ID
        )
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle("NGUIRAZE NET")
            .setContentText("Executor da fila ativo")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        startForeground(
            NOTIFICATION_ID,
            notificacao
        )

        when (intent?.action) {

            ACTION_INICIAR,
            ACTION_PROCESSAR_FILA,
            null -> {
                processarProximaFila()
            }
        }

        return START_STICKY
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

        val pedidoAtivo = preferencias.getString(
            "pedido_em_curso",
            ""
        ) ?: ""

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

        val limite = preferencias.getInt(
            "limite_diario_sim",
            10
        ).coerceIn(1, 100)

        val sim1 = preferencias.getInt("sim1_usados", 0)
        val sim2 = preferencias.getInt("sim2_usados", 0)

        val sim = when {
            sim1 < limite -> 1
            sim2 < limite -> 2
            else -> {
                Log.i(TAG, "Limite diário dos dois SIMs atingido.")
                return
            }
        }

        val filaBruta = preferencias.getString(
            "fila_pedidos",
            ""
        ) ?: ""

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

        if (
            id.isBlank() ||
            numero.isBlank() ||
            megas <= 0
        ) {
            Log.e(TAG, "Pedido inválido. Não foi iniciado.")
            return
        }

        val pedidoJson = JSONObject().apply {
            put("id", id)
            put("numero", numero)
            put("megas", megas)
            put("hora", hora)
            put("origemRemota", origemRemota)
        }

        // Retirar o pedido da fila e guardar o pedido ativo.
        val novaFila = JSONArray()

        for (i in 1 until fila.length()) {
            novaFila.put(fila.getJSONObject(i))
        }

        preferencias.edit()
            .putString("fila_pedidos", novaFila.toString())
            .putString("pedido_em_curso", pedidoJson.toString())
            .putInt("sim_selecionado", sim)
            .apply()

        ussdPedidoPrefs.edit()
            .putBoolean("ativo", true)
            .putString("numero", numero)
            .putInt("megas", megas)
            .putInt("sim", sim)
            .putLong("timestamp", System.currentTimeMillis())
            .apply()

        Log.i(
            TAG,
            "A iniciar pedido: $numero, $megas MB, SIM $sim."
        )

        iniciarUssd("*162#", sim, pedidoJson, novaFila)
    }

    // ============================================================
    // INICIAR USSD
    // ============================================================

    private fun iniciarUssd(
        codigoUssd: String,
        slotSim: Int,
        pedidoJson: JSONObject,
        filaRestante: JSONArray
    ) {

        val uri = Uri.parse(
            "tel:" + Uri.encode(codigoUssd)
        )

        val chamada = Intent(
            Intent.ACTION_CALL,
            uri
        ).apply {

            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            val simIndex = (slotSim - 1).coerceAtLeast(0)

            putExtra("com.android.phone.extra.slot", simIndex)
            putExtra("simSlot", simIndex)
            putExtra("slot", simIndex)
            putExtra("subscription", simIndex)
        }

        try {
            startActivity(chamada)

            Log.i(
                TAG,
                "USSD iniciado pelo SIM $slotSim."
            )

        } catch (e: Exception) {

            Log.e(
                TAG,
                "Não foi possível iniciar o USSD.",
                e
            )

            // Devolver o pedido ao início da fila.
            val filaRestaurada = JSONArray().apply {
                put(pedidoJson)

                for (i in 0 until filaRestante.length()) {
                    put(filaRestante.getJSONObject(i))
                }
            }

            preferencias.edit()
                .putString("fila_pedidos", filaRestaurada.toString())
                .remove("pedido_em_curso")
                .apply()

            ussdPedidoPrefs.edit()
                .putBoolean("ativo", false)
                .apply()
        }
    }

    // ============================================================
    // CONTROLO DO NOVO DIA
    // ============================================================

    private fun verificarNovoDia() {

        val hoje = SimpleDateFormat(
            "yyyy-MM-dd",
            Locale.getDefault()
        ).format(Date())

        val dataGuardada = preferencias.getString(
            "data_contadores",
            ""
        ) ?: ""

        if (dataGuardada != hoje) {

            preferencias.edit()
                .putInt("sim1_usados", 0)
                .putInt("sim2_usados", 0)
                .putString("data_contadores", hoje)
                .apply()

            Log.i(TAG, "Contadores diários reiniciados.")
        }
    }

    // ============================================================
    // REGISTAR RECEIVER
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

            registerReceiver(
                novoPedidoReceiver,
                filtro
            )
        }

        receptorRegistado = true
    }

    // ============================================================
    // CANAL DE NOTIFICAÇÃO
    // ============================================================

    private fun criarCanalNotificacao() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            val canal = NotificationChannel(
                CHANNEL_ID,
                "Executor NGUIRAZE NET",
                NotificationManager.IMPORTANCE_LOW
            )

            val gestor = getSystemService(
                NotificationManager::class.java
            )

            gestor.createNotificationChannel(canal)
        }
    }

    // ============================================================
    // DESTRUIÇÃO
    // ============================================================

    override fun onDestroy() {

        if (receptorRegistado) {
            unregisterReceiver(novoPedidoReceiver)
            receptorRegistado = false
        }

        Log.i(TAG, "Serviço encerrado.")

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
