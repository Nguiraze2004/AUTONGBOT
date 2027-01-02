package com.nguiraze.net

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.widget.Toast

class LicenseSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        val body = messages.joinToString("") { it.messageBody ?: "" }

        if (body.contains("NGUIRAZE ATIVAR:", ignoreCase = true)) {
            val res = LicenseManager.activateFromCode(context, body)
            res.onSuccess { dias ->
                Toast.makeText(context, "✅ Licença ativada por $dias dia(s)!", Toast.LENGTH_LONG).show()
            }.onFailure { err ->
                Toast.makeText(context, "❌ ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
