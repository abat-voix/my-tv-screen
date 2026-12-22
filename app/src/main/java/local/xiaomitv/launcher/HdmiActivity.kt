package local.xiaomitv.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

class HdmiActivity : Activity() {
    private lateinit var tvView: TvView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        tvView = TvView(this)
        status = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(tvView, MATCH_PARENT, MATCH_PARENT)
            addView(status, MATCH_PARENT, MATCH_PARENT)
        })
    }

    override fun onStart() {
        super.onStart()
        val id = intent.getStringExtra(INPUT_ID)
        val label = intent.getStringExtra(INPUT_LABEL) ?: getString(R.string.hdmi)
        if (id == null) {
            showStatus(getString(R.string.hdmi_failed, label))
            return
        }
        showStatus(getString(R.string.hdmi_waiting, label))
        tvView.setCallback(object : TvView.TvInputCallback() {
            override fun onVideoAvailable(inputId: String) {
                status.visibility = View.GONE
            }

            override fun onVideoUnavailable(inputId: String, reason: Int) {
                val message = when (reason) {
                    TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING,
                    TvInputManager.VIDEO_UNAVAILABLE_REASON_BUFFERING -> R.string.hdmi_waiting
                    TvInputManager.VIDEO_UNAVAILABLE_REASON_NOT_CONNECTED,
                    TvInputManager.VIDEO_UNAVAILABLE_REASON_WEAK_SIGNAL -> R.string.hdmi_no_signal
                    else -> R.string.hdmi_failed
                }
                showStatus(getString(message, label))
            }

            override fun onConnectionFailed(inputId: String) {
                showStatus(getString(R.string.hdmi_failed, label))
            }

            override fun onDisconnected(inputId: String) {
                showStatus(getString(R.string.hdmi_failed, label))
            }
        })
        try {
            tvView.tune(id, TvContract.buildChannelUriForPassthroughInput(id))
        } catch (_: SecurityException) {
            showStatus(getString(R.string.hdmi_failed, label))
        } catch (_: IllegalArgumentException) {
            showStatus(getString(R.string.hdmi_failed, label))
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) finish()
        return true
    }

    override fun onStop() {
        tvView.setCallback(null)
        tvView.reset()
        super.onStop()
    }

    private fun showStatus(message: String) {
        status.text = getString(R.string.hdmi_status, message)
        status.visibility = View.VISIBLE
    }

    companion object {
        private const val INPUT_ID = "input_id"
        private const val INPUT_LABEL = "input_label"

        fun intent(context: Context, inputId: String, label: String) =
            Intent(context, HdmiActivity::class.java)
                .putExtra(INPUT_ID, inputId)
                .putExtra(INPUT_LABEL, label)
    }
}
