package io.github.batutamonio.gtickets.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewTreeObserver
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import io.github.batutamonio.gtickets.R
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor

/**
 * Campo de texto como en GSalud: etiqueta pequeña y gris fija encima, el texto sin fondo y una
 * sola línea fina debajo, que toma el color principal mientras se escribe. En el XML lleva dentro
 * su EditText y la etiqueta en android:hint. Debajo puede mostrar un error en rojo o una nota.
 */
class Campo(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val etiqueta = TextView(context)
    private val nota = TextView(context)
    private val lapiz = Paint(Paint.ANTI_ALIAS_FLAG)
    private val densidad = resources.displayMetrics.density
    private var colorTexto = 0
    private var colorPrincipal = 0
    private var conError = false
    private var colorNota = 0

    /** El campo de texto de dentro. */
    val editText: EditText? get() = (0 until childCount).map { getChildAt(it) }.firstOrNull { it is EditText } as? EditText

    var hint: CharSequence?
        get() = etiqueta.text
        set(valor) {
            etiqueta.text = valor
        }

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        val a = context.obtainStyledAttributes(attrs, intArrayOf(android.R.attr.hint))
        etiqueta.text = a.getText(0)
        a.recycle()
        etiqueta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        addView(etiqueta, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        editText?.apply {
            background = null
            setPadding(0, (6 * densidad).toInt(), 0, (8 * densidad).toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }
        nota.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        nota.setPadding(0, (2 * densidad).toInt(), 0, 0)
        nota.visibility = View.GONE
        addView(nota, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        pintarColores()
    }

    /** Error en rojo debajo del campo (null lo quita). La línea también se pone roja. */
    fun error(texto: String?) {
        conError = texto != null
        colorNota = 0
        mostrarNota(texto)
    }

    /** Nota debajo del campo (null la quita), en gris o en [color]. */
    fun nota(texto: String?, color: Int = 0) {
        conError = false
        colorNota = color
        mostrarNota(texto)
    }

    private fun mostrarNota(texto: String?) {
        nota.text = texto ?: ""
        nota.visibility = if (texto == null) View.GONE else View.VISIBLE
        pintarColores()
    }

    private val alCambiarFoco = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ -> invalidate() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalFocusChangeListener(alCambiarFoco)
        pintarColores()
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalFocusChangeListener(alCambiarFoco)
        super.onDetachedFromWindow()
    }

    /** Colores de Personalizar colores: texto, etiqueta en gris y línea. */
    fun pintarColores() {
        if (isInEditMode) return
        colorTexto = context.getProperTextColor()
        colorPrincipal = context.getProperPrimaryColor()
        val rojo = context.getColor(R.color.rojo_error)
        etiqueta.setTextColor(if (conError) rojo else colorTexto.adjustAlpha(0.62f))
        nota.setTextColor(
            when {
                conError -> rojo
                colorNota != 0 -> colorNota
                else -> colorTexto.adjustAlpha(0.62f)
            }
        )
        editText?.apply {
            setTextColor(colorTexto)
            setHintTextColor(colorTexto.adjustAlpha(0.4f))
            highlightColor = colorPrincipal.adjustAlpha(0.4f)
        }
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val campo = editText ?: return
        val activo = campo.hasFocus()
        val grosor = (if (activo || conError) 2 else 1) * densidad
        lapiz.color = when {
            conError -> context.getColor(R.color.rojo_error)
            activo -> colorPrincipal
            else -> colorTexto.adjustAlpha(0.35f)
        }
        canvas.drawRect(campo.left.toFloat(), campo.bottom - grosor, campo.right.toFloat(), campo.bottom.toFloat(), lapiz)
    }
}
