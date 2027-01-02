package com.nguiraze.net

import android.content.Context
import android.provider.Settings
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object LicenseManager {
    private const val PREFS_NAME = "nguiraze_license_prefs"
    private const val KEY_EXPIRA_EM = "expira_em"
    private const val KEY_ULTIMO_USO = "ultimo_uso"
    private const val KEY_CODIGOS_USADOS = "codigos_usados"
    private const val SEGREDO = "NGUIRAZE_NET_MASTER_2027_JOAQUIM_#99"

        // Gera um ID curto e único do telemóvel (ex: A8F3-91C2)
    fun getDeviceId(context: Context): String {
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "00000000"
        val hash = MessageDigest.getInstance("SHA-256").digest(androidId.toByteArray())
        val hex = hash.joinToString("") { "%02X".format(it) }
        return "${hex.substring(0, 4)}-${hex.substring(4, 8)}"
    }

    // Verifica se a licença está ativa (com proteção contra recuar o relógio)
    fun isLicenseActive(context: Context): Boolean {
        val vipIds = setOf("0394-72FC", "4289-584E")
        if (getDeviceId(context) in vipIds) {
            return true
        }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val agora = System.currentTimeMillis()
        val ultimoUso = prefs.getLong(KEY_ULTIMO_USO, 0L)
        val expiraEm = prefs.getLong(KEY_EXPIRA_EM, 0L)

        // Se o cliente recuou a data do telemóvel, bloqueia
        if (agora < ultimoUso - 60_000L) {
            return false
        }

        prefs.edit().putLong(KEY_ULTIMO_USO, agora).apply()
        return expiraEm > agora
    }

    // Valida o SMS: NGUIRAZE ATIVAR:A8F3-91C2|30D|9F4E2B7A1C
    fun activateFromCode(context: Context, rawText: String): Result<Int> {
        val prefix = "NGUIRAZE ATIVAR:"
        val idx = rawText.indexOf(prefix, ignoreCase = true)
        if (idx == -1) return Result.failure(Exception("Formato de código inválido."))

        val codePart = rawText.substring(idx + prefix.length).trim().split(Regex("\\s+")).first()
        val parts = codePart.split("|")
        if (parts.size != 3) return Result.failure(Exception("Código incompleto."))

        val deviceId = parts[0].uppercase()
        val diasStr = parts[1].uppercase().removeSuffix("D")
        val assinaturaRecebida = parts[2].uppercase()

        val meuDeviceId = getDeviceId(context)
        if (deviceId != meuDeviceId) {
            return Result.failure(Exception("Este código pertence a outro telemóvel."))
        }

        val dias = diasStr.toIntOrNull() ?: return Result.failure(Exception("Duração inválida."))
        val payload = "$deviceId|${dias}D"
        val assinaturaEsperada = gerarHmac(payload, SEGREDO)

        if (assinaturaRecebida != assinaturaEsperada) {
            return Result.failure(Exception("Assinatura inválida! Código adulterado."))
        }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val usados = prefs.getStringSet(KEY_CODIGOS_USADOS, mutableSetOf())?.toMutableSet() ?: mutableSetOf()
        if (usados.contains(codePart)) {
            return Result.failure(Exception("Este código já foi usado!"))
        }

        val agora = System.currentTimeMillis()
        val expiraAtual = prefs.getLong(KEY_EXPIRA_EM, 0L)
        val base = if (expiraAtual > agora) expiraAtual else agora
        val novoExpira = base + (dias.toLong() * 24L * 60L * 60L * 1000L)

        usados.add(codePart)
        prefs.edit()
            .putLong(KEY_EXPIRA_EM, novoExpira)
            .putLong(KEY_ULTIMO_USO, agora)
            .putStringSet(KEY_CODIGOS_USADOS, usados)
            .apply()

        return Result.success(dias)
    }

    private fun gerarHmac(data: String, key: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(), "HmacSHA256"))
        return mac.doFinal(data.toByteArray())
            .joinToString("") { "%02X".format(it) }
            .take(10)
    }
}
