
package com.nguiraze.net

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat

class FilaExecutorService : Service() {

    companion object {
        const val ACTION_INICIAR = "com.nguiraze.net.INICIAR_FILA"
        const val ACTION_PARAR = "com.nguiraze.net.PARAR_FILA"
        const val ACTION_NOVO_PEDIDO = "com.nguiraze.net.NOVO_PEDIDO_SMS"

        private const val TAG = "NGUIRAZE_FILA"
        private const val CHANNEL_ID = "nguiraze_executor"
        private const val NOTIFICATION_ID = 2001
    }

    private var receptorRegistado = false

    private val novoPedidoReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {

            if (intent?.action != ACTION_NOVO_PEDIDO) return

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
                "Aviso recebido pelo serviço. Existem comandos pendentes: ${pendentes.isNotBlank()}"
            )

            // A próxima etapa vai processar estes pedidos.
        }
    }

    override fun onCreate() {
        super.onCreate()

        criarCanalNotificacao()
        registarReceptor()
    }

    private fun registarReceptor() {
        if (receptorRegistado) return

        val filtro = IntentFilter(ACTION_NOVO_PEDIDO)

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

        Log.i(TAG, "Serviço preparado para receber novos pedidos")
    }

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

        val notificacao = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle("NGUIRAZE NET")
            .setContentText("Serviço de execução da fila ativo")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        startForeground(NOTIFICATION_ID, notificacao)

        return START_STICKY
    }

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

    override fun onDestroy() {
        if (receptorRegistado) {
            unregisterReceiver(novoPedidoReceiver)
            receptorRegistado = false
        }

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
