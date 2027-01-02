package com.nguiraze.net

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class LicenseActivity : Activity() {

    // ⚠️ SUBSTITUI pelo teu número real com código de país (ex: 25884xxxxxxx)
    private val TELEFONE_ADMIN = "2588512194010"
    private val TELEFONE_EXIBICAO = "+258 85 219 4010"
    private val NOME_ADMIN = "Nguiraze"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val deviceId = LicenseManager.getDeviceId(this)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0B11"))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(28), dp(18), dp(28))
        }
        scroll.addView(root)

        // --- CABEÇALHO ---
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(18))
        }
        val title = TextView(this).apply {
            text = "Administrador"
            setTextColor(Color.WHITE)
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClose = TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#B0B0C0"))
            textSize = 18f
            gravity = Gravity.CENTER
            background = roundBg("#181822", 100f, "#2A2A3A", 1)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setOnClickListener { finish() }
        }
        header.addView(title)
        header.addView(btnClose)
        root.addView(header)

        // --- CARTÃO DO ADMINISTRADOR ---
        val adminCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = roundBg("#14141E", 18f, "#262636", 1)
            layoutParams = bottomMargin(20)
        }
        val logoBox = TextView(this).apply {
            text = "N"
            setTextColor(Color.parseColor("#4ADE80"))
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundBg("#1A2E22", 14f, "#2D5A3E", 2)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                rightMargin = dp(14)
            }
        }
        val adminInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        adminInfo.addView(TextView(this).apply {
            text = NOME_ADMIN
            setTextColor(Color.WHITE)
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
        })
        adminInfo.addView(TextView(this).apply {
            text = TELEFONE_EXIBICAO
            setTextColor(Color.parseColor("#8A8AA3"))
            textSize = 13f
        })
        val badgeOnline = TextView(this).apply {
            text = "Online"
            setTextColor(Color.parseColor("#4ADE80"))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = roundBg("#132A1C", 50f, "#1E4D31", 1)
        }
        adminCard.addView(logoBox)
        adminCard.addView(adminInfo)
        adminCard.addView(badgeOnline)
        root.addView(adminCard)

        // --- SECÇÃO CONTACTAR ---
        root.addView(sectionLabel("CONTACTAR"))

        root.addView(createContactRow(
            icon = "💬",
            iconColor = "#22C55E",
            iconBg = "#122A1E",
            title = "WhatsApp",
            subtitle = "Resposta mais rápida"
        ) {
            abrirWhatsApp("Olá $NOME_ADMIN! Quero ativar uma licença na app NGUIRAZE NET.\nMeu ID: $deviceId")
        })

        root.addView(createContactRow(
            icon = "✉️",
            iconColor = "#818CF8",
            iconBg = "#1E1B3A",
            title = "SMS",
            subtitle = TELEFONE_ADMIN.removePrefix("258")
        ) {
            abrirSms("Quero ativar a app NGUIRAZE NET. ID: $deviceId")
        })

        // --- SECÇÃO PLANOS DISPONÍVEIS ---
        root.addView(sectionLabel("PLANOS DISPONÍVEIS").apply {
            setPadding(0, dp(16), 0, dp(10))
        })

        data class Plano(
            val nome: String,
            val dias: String,
            val preco: String,
            val cor: String,
            val bgIcon: String,
            val icon: String,
            val popular: Boolean = false
        )

        val planos = listOf(
            Plano("Diário", "1 dia", "50 MT", "#FBBF24", "#2B2414", "➤"),
            Plano("Semanal", "7 dias", "100 MT", "#818CF8", "#1E1B3A", "☰"),
            Plano("Mensal", "30 dias", "400 MT", "#4ADE80", "#132A1C", "✓", popular = true),
            Plano("Trimestral", "90 dias", "1150 MT", "#38BDF8", "#122633", "▮"),
            Plano("Semestral", "180 dias", "2200 MT", "#2DD4BF", "#112926", "$"),
            Plano("Anual", "365 dias", "4000 MT", "#F87171", "#2D1619", "!")
        )

        for (p in planos) {
            root.addView(createPlanRow(p.icon, p.cor, p.bgIcon, p.nome, p.dias, p.preco, p.popular) {
                abrirWhatsApp(
                    "Olá $NOME_ADMIN! Quero comprar o plano *${p.nome}* (${p.dias} - ${p.preco}) para a app NGUIRAZE NET.\nMeu ID: $deviceId"
                )
            })
        }

        // --- SECÇÃO ATIVAÇÃO MANUAL / ID DO DISPOSITIVO ---
        root.addView(sectionLabel("ATIVAR LICENÇA").apply {
            setPadding(0, dp(18), 0, dp(8))
        })

        val activationCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = roundBg("#14141E", 18f, "#262636", 1)
        }
        activationCard.addView(TextView(this).apply {
            text = "ID deste telemóvel: $deviceId"
            setTextColor(Color.parseColor("#B0B0C0"))
            textSize = 13f
            setPadding(0, 0, 0, dp(10))
        })

        val inputCodigo = EditText(this).apply {
            hint = "Inserir código de activação"
            setHintTextColor(Color.parseColor("#6B6B82"))
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = roundBg("#0B0B11", 12f, "#2A2A3A", 1)
            layoutParams = bottomMargin(12)
        }
        activationCard.addView(inputCodigo)

        val btnAtivar = Button(this).apply {
            text = "ACTIVAR"
            setTextColor(Color.parseColor("#0B0B11"))
            setTypeface(null, Typeface.BOLD)
            background = roundBg("#4ADE80", 12f, null, 0)
            setOnClickListener {
                val codigo = inputCodigo.text.toString().trim()
                if (codigo.isEmpty()) {
                    Toast.makeText(this@LicenseActivity, "Insere um código válido.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val resultado = LicenseManager.activateFromCode(this@LicenseActivity, codigo)
                resultado.onSuccess { dias ->
                    Toast.makeText(this@LicenseActivity, "Licença ativada por $dias dias!", Toast.LENGTH_LONG).show()
                    startActivity(Intent(this@LicenseActivity, MainActivity::class.java))
                    finish()
                }.onFailure { erro ->
                    Toast.makeText(this@LicenseActivity, erro.message ?: "Código inválido.", Toast.LENGTH_LONG).show()
                }
            }
        }
        activationCard.addView(btnAtivar)
        root.addView(activationCard)

        setContentView(scroll)
    }

    private fun abrirWhatsApp(mensagem: String) {
        val url = "https://wa.me/$TELEFONE_ADMIN?text=${Uri.encode(mensagem)}"
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, "WhatsApp não encontrado.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun abrirSms(mensagem: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$TELEFONE_ADMIN")).apply {
            putExtra("sms_body", mensagem)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "App de SMS não encontrada.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sectionLabel(texto: String): TextView {
        return TextView(this).apply {
            text = texto
            setTextColor(Color.parseColor("#7D7D96"))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.08f
            setPadding(0, dp(4), 0, dp(10))
        }
    }

    private fun createContactRow(
        icon: String,
        iconColor: String,
        iconBg: String,
        title: String,
        subtitle: String,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(16), dp(14))
            background = roundBg("#14141E", 16f, "#232333", 1)
            layoutParams = bottomMargin(10)
            setOnClickListener { onClick() }

            addView(TextView(context).apply {
                text = icon
                setTextColor(Color.parseColor(iconColor))
                textSize = 18f
                gravity = Gravity.CENTER
                background = roundBg(iconBg, 12f, null, 0)
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                    rightMargin = dp(14)
                }
            })

            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(context).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            })
            col.addView(TextView(context).apply {
                text = subtitle
                setTextColor(Color.parseColor("#8A8AA3"))
                textSize = 12f
            })
            addView(col)

            addView(TextView(context).apply {
                text = "›"
                setTextColor(Color.parseColor("#7D7D96"))
                textSize = 22f
            })
        }
    }

    private fun createPlanRow(
        icon: String,
        cor: String,
        bgIcon: String,
        nome: String,
        dias: String,
        preco: String,
        popular: Boolean,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(16), dp(14))
            background = roundBg("#14141E", 16f, if (popular) "#234732" else "#232333", 1)
            layoutParams = bottomMargin(10)
            setOnClickListener { onClick() }

            addView(TextView(context).apply {
                text = icon
                setTextColor(Color.parseColor(cor))
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = roundBg(bgIcon, 12f, null, 0)
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                    rightMargin = dp(14)
                }
            })

            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            topRow.addView(TextView(context).apply {
                text = nome
                setTextColor(Color.WHITE)
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            })
            if (popular) {
                topRow.addView(TextView(context).apply {
                    text = "Popular"
                    setTextColor(Color.parseColor("#4ADE80"))
                    textSize = 10f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(8), dp(2), dp(8), dp(2))
                    background = roundBg("#132A1C", 50f, null, 0)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { leftMargin = dp(8) }
                })
            }
            col.addView(topRow)
            col.addView(TextView(context).apply {
                text = dias
                setTextColor(Color.parseColor("#8A8AA3"))
                textSize = 12f
            })
            addView(col)

            addView(TextView(context).apply {
                text = preco
                setTextColor(Color.parseColor(cor))
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, 0, dp(6), 0)
            })
            addView(TextView(context).apply {
                text = "⌄"
                setTextColor(Color.parseColor("#7D7D96"))
                textSize = 16f
            })
        }
    }

    private fun roundBg(fillHex: String, radiusDp: Float, strokeHex: String?, strokeWidthDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            if (strokeHex != null && strokeWidthDp > 0) {
                setStroke(dp(strokeWidthDp), Color.parseColor(strokeHex))
            }
        }
    }

    private fun bottomMargin(marginDp: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(marginDp)
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
