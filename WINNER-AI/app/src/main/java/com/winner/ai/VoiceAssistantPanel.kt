package com.winner.ai

import android.app.Dialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.sin

class VoiceAssistantPanel(private val activity: AppCompatActivity, private val listener: Listener) {
    interface Listener {
        fun onListen()
        fun onStop()
        fun onSend(text: String)
        fun onSpeakText(text: String)
        fun onSpeakLast()
        fun onStartWakeWord()
        fun onStopWakeWord()
        fun onTtsSettings()
        fun onVoiceSettings()
        fun onDismiss()
    }
    private var dialog: Dialog? = null
    private var statusView: TextView? = null
    private var inputView: EditText? = null
    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    fun show() {
        if (dialog?.isShowing == true) return
        val scroll = ScrollView(activity).apply { isFillViewport = true }
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(14), dp(18), dp(18))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(27, 28, 42), Color.rgb(8, 11, 19))).apply {
                cornerRadii = floatArrayOf(dp(27).toFloat(),dp(27).toFloat(),dp(27).toFloat(),dp(27).toFloat(),0f,0f,0f,0f)
                setStroke(dp(1), Color.rgb(91, 48, 69))
            }
        }
        scroll.addView(root)
        val header = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val labels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(TextView(activity).apply { text="WINNER VOICE"; textSize=17f; setTextColor(Color.WHITE); setTypeface(typeface, android.graphics.Typeface.BOLD) })
        labels.addView(TextView(activity).apply { text="دستیار صوتی هوشمند"; textSize=11f; setTextColor(Color.LTGRAY); setPadding(0,dp(3),0,0) })
        header.addView(labels, LinearLayout.LayoutParams(0,-2,1f))
        header.addView(btn("×", Color.rgb(53,39,55)) { dismiss() }, LinearLayout.LayoutParams(dp(42),dp(42)))
        root.addView(header)
        root.addView(VoicePulseOrb(activity), LinearLayout.LayoutParams(dp(170),dp(170)).apply { gravity=Gravity.CENTER; topMargin=dp(8) })
        statusView = TextView(activity).apply {
            text="آماده‌ام؛ برای صحبت دکمهٔ میکروفون را بزن."
            textSize=12f; gravity=Gravity.CENTER; setTextColor(Color.rgb(213,219,232)); setPadding(dp(6),dp(4),dp(6),dp(12))
        }
        root.addView(statusView)
        val row1 = row()
        row1.addView(btn("🎙 صحبت",Color.rgb(168,31,64)){ listener.onListen() }, weighted())
        row1.addView(btn("■ توقف",Color.rgb(48,52,68)){ listener.onStop() }, weighted(dp(5)))
        row1.addView(btn("▶ پاسخ",Color.rgb(48,52,68)){ listener.onSpeakLast() }, weighted(dp(5)))
        root.addView(row1)
        val row2 = row().apply { setPadding(0,dp(8),0,0) }
        row2.addView(btn("فعال‌سازی «سلام وینر»",Color.rgb(38,57,64)){ listener.onStartWakeWord() }, weighted())
        row2.addView(btn("توقف بیدارباش",Color.rgb(48,52,68)){ listener.onStopWakeWord() }, weighted(dp(5)))
        root.addView(row2)
        val row3 = row().apply { setPadding(0,dp(8),0,dp(12)) }
        row3.addView(btn("انتخاب موتور و صدا",Color.rgb(36,41,57)){ listener.onTtsSettings() }, weighted())
        row3.addView(btn("سرعت و تُن صدا",Color.rgb(36,41,57)){ listener.onVoiceSettings() }, weighted(dp(5)))
        root.addView(row3)
        val composer = LinearLayout(activity).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(11),dp(10),dp(11),dp(10))
            background=GradientDrawable().apply { setColor(Color.rgb(25,31,44)); cornerRadius=dp(17).toFloat(); setStroke(dp(1),Color.rgb(68,76,94)) }
        }
        composer.addView(TextView(activity).apply { text="فرمان یا پیام"; textSize=10f; setTextColor(Color.LTGRAY) })
        val inputRow=row().apply { setPadding(0,dp(7),0,0) }
        inputView=EditText(activity).apply {
            hint="مثلاً: آخرین پاسخ را بخوان..."
            textSize=13f; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL; textDirection=View.TEXT_DIRECTION_FIRST_STRONG
            minLines=1; maxLines=3; setPadding(dp(10),dp(9),dp(10),dp(9))
            background=GradientDrawable().apply { setColor(Color.rgb(12,17,27)); cornerRadius=dp(12).toFloat() }
        }
        inputRow.addView(inputView,LinearLayout.LayoutParams(0,-2,1f))
        inputRow.addView(btn("ارسال ➤",Color.rgb(173,31,64)){
            val text=inputView?.text?.toString()?.trim().orEmpty()
            if(text.isNotBlank()) listener.onSend(text)
        },LinearLayout.LayoutParams(dp(88),dp(46)).apply { marginStart=dp(6) })
        composer.addView(inputRow)
        composer.addView(btn("🔊 خواندن همین متن با صدای انتخاب‌شده",Color.rgb(43,54,69)){
            val text=inputView?.text?.toString()?.trim().orEmpty()
            if(text.isNotBlank()) listener.onSpeakText(text)
        },LinearLayout.LayoutParams(-1,dp(42)).apply { topMargin=dp(7) })
        root.addView(composer)

        dialog=Dialog(activity)
        dialog?.setContentView(scroll)
        dialog?.setOnDismissListener { statusView=null; inputView=null; listener.onDismiss() }
        dialog?.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND); setDimAmount(0.58f)
            attributes=attributes.apply { gravity=Gravity.BOTTOM }
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog?.show()
        dialog?.window?.apply {
            setLayout(WindowManager.LayoutParams.MATCH_PARENT,minOf((activity.resources.displayMetrics.heightPixels*.84f).toInt(),dp(680)))
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            attributes=attributes.apply { gravity=Gravity.BOTTOM }
        }
    }
    private fun row()=LinearLayout(activity).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER }
    private fun weighted(margin:Int=0)=LinearLayout.LayoutParams(0,dp(44),1f).apply { if(margin>0) marginStart=margin }
    private fun btn(text:String,color:Int,action:()->Unit)=Button(activity).apply {
        this.text=text; textSize=11f; isAllCaps=false; setTextColor(Color.WHITE)
        minHeight=dp(40); minimumHeight=dp(40); setPadding(dp(4),0,dp(4),0)
        background=GradientDrawable().apply { setColor(color); cornerRadius=dp(12).toFloat(); setStroke(dp(1),Color.argb(75,200,205,225)) }
        stateListAnimator=null; setOnClickListener { action() }
    }
    fun setStatus(text:String) { statusView?.text=text }
    fun setTranscript(text:String) { inputView?.setText(text); inputView?.setSelection(inputView?.text?.length ?: 0) }
    fun dismiss() { dialog?.dismiss(); dialog=null }
}

private class VoicePulseOrb(context:Context):View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val density=resources.displayMetrics.density
    private var phase=0f
    private val handler=Handler(Looper.getMainLooper())
    private val pulse=object:Runnable { override fun run(){ phase+=.075f; invalidate(); handler.postDelayed(this,42L) } }
    private fun d(v:Float)=v*density
    override fun onAttachedToWindow(){ super.onAttachedToWindow(); handler.removeCallbacks(pulse); handler.post(pulse) }
    override fun onDetachedFromWindow(){ handler.removeCallbacks(pulse); super.onDetachedFromWindow() }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        val cx=width/2f; val cy=height/2f; val r=minOf(width,height)*.29f
        paint.style=Paint.Style.FILL
        paint.shader=RadialGradient(cx,cy,r*2.2f,intArrayOf(Color.argb(85,255,40,92),Color.argb(25,105,61,144),Color.TRANSPARENT),null,Shader.TileMode.CLAMP)
        canvas.drawCircle(cx,cy,r*2.2f,paint); paint.shader=null
        paint.style=Paint.Style.STROKE; paint.strokeWidth=d(1.3f)
        paint.color=Color.argb(100,255,117,153); canvas.drawCircle(cx,cy,r*(1.4f+.04f*sin(phase.toDouble()).toFloat()),paint)
        paint.color=Color.argb(75,110,178,255); canvas.drawCircle(cx,cy,r*(1.62f+.04f*sin((phase+1).toDouble()).toFloat()),paint)
        paint.style=Paint.Style.FILL
        paint.shader=RadialGradient(cx-r*.3f,cy-r*.4f,r*1.65f,intArrayOf(Color.rgb(255,190,203),Color.rgb(246,48,96),Color.rgb(101,19,58),Color.rgb(18,22,42)),floatArrayOf(0f,.3f,.72f,1f),Shader.TileMode.CLAMP)
        canvas.drawCircle(cx,cy,r,paint); paint.shader=null
        paint.color=Color.argb(100,255,255,255); canvas.drawOval(cx-r*.55f,cy-r*.72f,cx+r*.08f,cy-r*.5f,paint)
        paint.color=Color.WHITE
        for(i in 0 until 9){ val h=d(5f)+d(15f)*(.5f+.5f*sin((phase*1.8f+i*.62f).toDouble()).toFloat()); val x=cx+(i-4)*d(8f); canvas.drawRoundRect(x-d(1.5f),cy+r*1.12f-h/2,x+d(1.5f),cy+r*1.12f+h/2,d(2f),d(2f),paint) }
    }
}
