package local.xiaomitv.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.view.View

class NetworkIndicator(context: Context, private val accent: Int) : View(context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { main.post(sample) }
        override fun onLost(network: Network) { main.post(sample) }
    }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.9f
        setShadowLayer(2f, 0f, 0.8f, Color.BLACK)
    }
    private val socket = Path().apply {
        moveTo(3f, 4f)
        lineTo(21f, 4f)
        lineTo(21f, 16f)
        lineTo(17f, 16f)
        lineTo(17f, 19f)
        lineTo(7f, 19f)
        lineTo(7f, 16f)
        lineTo(3f, 16f)
        close()
        for (i in 0..3) {
            moveTo(7.5f + i * 3, 8f)
            rLineTo(0f, 2.5f)
        }
    }
    private var wired = false
    private var offline = true
    private var bars = 3
    private val sample = Runnable { refresh() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        manager?.registerDefaultNetworkCallback(callback, main)
        refresh()
    }

    override fun onDetachedFromWindow() {
        manager?.unregisterNetworkCallback(callback)
        main.removeCallbacks(sample)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        refresh()
    }

    @Suppress("DEPRECATION")
    private fun refresh() {
        main.removeCallbacks(sample)
        if (!isAttachedToWindow || windowVisibility != VISIBLE) return
        val caps = manager?.let { it.getNetworkCapabilities(it.activeNetwork) }
        wired = caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        offline = caps == null
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        pen.color = when {
            offline -> Color.rgb(255, 103, 103)
            validated -> accent
            else -> Color.rgb(255, 176, 66)
        }
        bars = 3
        if (!wired && caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
            // Default network callbacks do not report every change in signal level.
            val rssi = wifi?.connectionInfo?.rssi
            if (rssi != null && rssi in -126..-1) {
                bars = WifiManager.calculateSignalLevel(rssi, 4)
            }
            main.postDelayed(sample, 15000L)
        }
        val name = if (wired) "Ethernet" else "Wi-Fi"
        contentDescription = when {
            offline -> "Нет подключения к сети"
            validated -> name
            else -> "$name, доступ в интернет не подтверждён"
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.scale(width / 24f, height / 24f)
        pen.style = Paint.Style.STROKE
        if (wired) {
            canvas.drawPath(socket, pen)
            return
        }
        for (i in 1..3) {
            val r = i * 4.8f
            pen.alpha = if (offline || i <= bars) 255 else 80
            canvas.drawArc(12f-r, 18.6f-r, 12f+r, 18.6f+r, 226f, 88f, false, pen)
        }
        pen.alpha = 255
        if (offline) canvas.drawLine(3f, 3f, 21f, 21f, pen)
        pen.style = Paint.Style.FILL
        canvas.drawCircle(12f, 18.6f, 1.55f, pen)
    }
}
