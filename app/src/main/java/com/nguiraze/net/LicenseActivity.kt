package com.nguiraze.net

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class LicenseActivity : Activity() {

    private val ADMIN_NOME = "Joaquim"
    private val ADMIN_WHATSAPP = "258852194010" // Troca se quiseres outro número
    private val ADMIN_SMS = "852194010"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Se já estiver ativa, vai direto para a MainActivity
        if (LicenseManager.isLicenseActive(this)) {
            abrirMain()
            return
        }

        val deviceId = LicenseManager.getDeviceId(this)

        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1117"))
            isFillViewport = true
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 72, 48, 60)
        }

        // Cabeçalho
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 90 }
        }

        val brand = TextView(this).apply {
            text = "NGUIRAZE NET"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val statusBadge = TextView(this).apply {
            text = " • Admin online "
            textSize = 13f
            setTextColor(Color.parseColor("#34D399"))
            setPadding(24, 12, 24, 12)
            background = roundBg("#064E3B", "#10B981", 40f, 2)
        }

        header.addView(brand)
        header.addView(statusBadge)
        container.addView(header)

        // Ícone ampulheta
        val iconCircle = TextView(this).apply {
            text = "⏳"
            textSize = 36f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(180, 180).apply { bottomMargin = 48 }
            background = roundBg("#1F242D", "#D4A017", 90f, 3)
        }
        container.addView(iconCircle)

        // Título
        val title = TextView(this).apply {
            text = "Sem plano activo"
            textSize = 28f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 20 }
        }
        container.addView(title)

        // Subtítulo
        val subtitle = TextView(this).apply {
            text = "Pede a activação do teu plano NGUIRAZE NET\npara começar a usar a app."
            textSize = 15f
            setTextColor(Color.parseColor("#9CA3AF"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 36 }
        }
        container.addView(subtitle)

        // Cartão do Device ID (toque para copiar)
        val idCard = TextView(this).apply {
            text = "ID do telemóvel: $deviceId  📋"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F59E0B"))
            gravity = Gravity.CENTER
            setPadding(36, 22, 36, 22)
            background = roundBg("#161B22", "#30363D", 20f, 2)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 48 }
            setOnClickListener {
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Device ID", deviceId))
                Toast.makeText(this@LicenseActivity, "ID copiado: $deviceId", Toast.LENGTH_SHORT).show()
            }
        }
        container.addView(idCard)

        // Botão Ver planos de renovação
        val btnPlanos = Button(this).apply {
            text = "↻  Ver planos de renovação"
            textSize = 15f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundBg("#6366F1", "#818CF8", 40f, 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                130
            ).apply { bottomMargin = 28 }
            setOnClickListener { mostrarPlanos(deviceId) }
        }
        container.addView(btnPlanos)

        // Botão Pedir Reactivação Online (WhatsApp)
        val btnPedir = Button(this).apply {
            text = "➤  Pedir Reactivação Online"
            textSize = 15f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundBg("#10B981", "#34D399", 40f, 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                130
            ).apply { bottomMargin = 36 }
            setOnClickListener {
                abrirWhatsApp("Olá $ADMIN_NOME! Quero activar o plano da app NGUIRAZE NET.\nMeu ID: $deviceId")
            }
        }
        container.addView(btnPedir)

        // Aviso SMS
        val avisoSms = TextView(this).apply {
            text = "Após aprovação, receberás o SMS de activação."
            textSize = 13f
            setTextColor(Color.parseColor("#F59E0B"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 36 }
        }
        container.addView(avisoSms)

        // Botão Já tenho um código
        val btnCodigo = TextView(this).apply {
            text = "Já tenho um código"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#818CF8"))
            gravity = Gravity.CENTER
            setPadding(24, 20, 24, 20)
            setOnClickListener { mostrarDialogoCodigo() }
        }
        container.addView(btnCodigo)

        root.addView(container)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (LicenseManager.isLicenseActive(this)) {
            abrirMain()
        }
    }

    private fun mostrarPlanos(deviceId: String) {
        val planos = arrayOf(
            "Diário (1 dia) — 50 MT",
            "Semanal (7 dias) — 100 MT",
            "Mensal (30 dias) — 400 MT ★ Popular",
            "Trimestral (90 dias) — 1150 MT",
            "Semestral (180 dias) — 2200 MT",
            "Anual (365 dias) — 4000 MT"
        )

        AlertDialog.Builder(this)
            .setTitle("Planos disponíveis ($ADMIN_NOME)")
            .setItems(planos) { _, which ->
                val escolhido = planos[which]
                abrirWhatsApp("Olá $ADMIN_NOME! Quero activar o plano *$escolhido* da app NGUIRAZE NET.\nMeu ID: $deviceId")
            }
            .setNeutralButton("Enviar SMS") { _, _ ->
                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$ADMIN_SMS")).apply {
                    putExtra("sms_body", "Quero activar plano NGUIRAZE NET. ID: $deviceId")
                }
                startActivity(intent)
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun mostrarDialogoCodigo() {
        val input = EditText(this).apply {
            hint = "NGUIRAZE ATIVAR:XXXX-XXXX|30D|..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(32, 28, 32, 28)
        }

        AlertDialog.Builder(this)
            .setTitle("Inserir código de activação")
            .setView(input)
            .setPositiveButton("Activar") { _, _ ->
                val code = input.text.toString().trim()
                val res = LicenseManager.activateFromCode(this, code)
                res.onSuccess { dias ->
                    Toast.makeText(this, "✅ Licença activada por $dias dia(s)!", Toast.LENGTH_LONG).show()
                    abrirMain()
                }.onFailure { err ->
                    Toast.makeText(this, "❌ ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun abrirWhatsApp(msg: String) {
        try {
            val url = "https://wa.me/$ADMIN_WHATSAPP?text=" + Uri.encode(msg)
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, "Não foi possível abrir o WhatsApp.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun abrirMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun roundBg(fill: String, stroke: String, radius: Float, strokeWidth: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fill))
            cornerRadius = radius
            if (strokeWidth > 0) setStroke(strokeWidth, Color.parseColor(stroke))
        }
    }
}
