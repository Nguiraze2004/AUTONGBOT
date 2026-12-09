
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

class FilaExecutorService : Service() {

    companion object {
        const val ACTION_INICIAR = "com.nguiraze.net.INICIAR_FILA"
        const val ACTION_PARAR = "com.nguiraze.net.PARAR_FILA"
        const val ACTION_NOVO_PEDIDO = "com.nguiraze.net.NOVO_PEDIDO_SMS"

        const val ACTION_USSD_TERMINADO =
            "com.nguiraze.net.USSD_TERMINADO"

        private const val TAG = "NGUIRAZE_FILA"
        private const val CHANNEL_ID = "nguiraze_executor"
        private const val NOTIFICATION_ID = 2001
    }

    private var receptorRegistado = false

    // ============================================================
    // RECEBER AVISOS DA FILA E DO USSD
    // ============================================================

    private val novoPedidoReceiver = object : BroadcastReceiver() {

        override fun onReceive(context: Context?, intent: Intent?) {

            when (intent?.action) {

                ACTION_NOVO_PEDIDO -> {

                    val prefs = getSharedPreferences(
                        "nguiraze_net_dados",
                        Context.MODE_PRIVATE
                    )

                    val pendentes = prefs.getString(
                        "ngsync_pendentes_sms",
                        ""
                    ) ?: ""

                    Log.i(
                        TAG,
                        "Novo aviso recebido. Comandos pendentes: ${pendentes.isNotBlank()}"
                    )
                }

                ACTION_USSD_TERMINADO -> {

                    Log.i(
                        TAG,
                        "Transferência USSD terminada. Serviço recebeu o aviso."
                    )
                }
            }
        }
    }

    // ============================================================
    // INICIALIZAÇÃO DO SERVIÇO
    // ============================================================

    override fun onCreate() {
        super.onCreate()

        criarCanalNotificacao()
        registarReceptor()

        Log.i(TAG, "Serviço criado.")
    }

    // ============================================================
    // INICIAR USSD PELO SERVIÇO
    // ============================================================

    private fun iniciarUssd(
        codigoUssd: String,
        slotSim: Int = 1
    ) {

        if (
            checkSelfPermission(Manifest.permission.CALL_PHONE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "Permissão CALL_PHONE não concedida.")
            return
        }

        val uri = Uri.parse(
            "tel:" + Uri.encode(codigoUssd)
        )

        val intent = Intent(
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

            startActivity(intent)

            Log.i(
                TAG,
                "USSD iniciado pelo SIM $slotSim: $codigoUssd"
            )

        } catch (e: Exception) {

            Log.e(
                TAG,
                "Não foi possível iniciar o USSD.",
                e
            )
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

        Log.i(
            TAG,
            "Serviço preparado para receber pedidos e resultados USSD."
        )
    }

    // ============================================================
    // INICIAR / PARAR SERVIÇO
    // ============================================================

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        if (intent?.action == ACTION_PARAR) {

            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()

            return START_NOT_STICKY
        }

        val notificacao = NotificationCompat.Builder(
            this,
            CHANNEL_ID
        )
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle("NGUIRAZE NET")
            .setContentText("Serviço de execução da fila ativo")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        startForeground(
            NOTIFICATION_ID,
            notificacao
        )

        Log.i(TAG, "Serviço de execução iniciado.")

        return START_STICKY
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
    // DESTRUIÇÃO DO SERVIÇO
    // ============================================================

    override fun onDestroy() {

        if (receptorRegistado) {

            unregisterReceiver(novoPedidoReceiver)
            receptorRegistado = false
        }

        Log.i(TAG, "Serviço de execução encerrado.")

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
