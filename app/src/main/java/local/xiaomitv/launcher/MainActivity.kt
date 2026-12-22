package local.xiaomitv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.res.ColorStateList
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.os.Bundle
import android.os.Handler
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.text.Collator

class MainActivity : Activity() {
    private val preferences by lazy { getSharedPreferences("home", MODE_PRIVATE) }
    private val wallpaper by lazy { Wallpaper(this) }
    private var focusedKey: String? = null
    private var displayedTiles: List<Pair<String, String>>? = null

    private val inputManager by lazy { getSystemService(TvInputManager::class.java) }
    private val indicators = mutableMapOf<String, TextView>()
    private val inputCallback = object : TvInputManager.TvInputCallback() {
        override fun onInputStateChanged(inputId: String, state: Int) {
            indicators[inputId]?.let { showState(it, state) }
        }

        override fun onInputAdded(inputId: String) = refreshStates()
        override fun onInputRemoved(inputId: String) = refreshStates()
        override fun onInputUpdated(inputId: String) = refreshStates()
    }

    override fun onStart() {
        super.onStart()
        inputManager?.registerCallback(inputCallback, Handler(mainLooper))
    }

    override fun onStop() {
        inputManager?.unregisterCallback(inputCallback)
        super.onStop()
    }

    private fun refreshStates() {
        val manager = inputManager
        val known = manager?.tvInputList.orEmpty().map { it.id }.toSet()
        for ((id, indicator) in indicators) {
            val state = if (id in known) {
                try {
                    manager?.getInputState(id)
                } catch (_: IllegalArgumentException) {
                    // The input may disappear between enumeration and lookup.
                    null
                } catch (_: SecurityException) {
                    null
                }
            } else null
            showState(indicator, state)
        }
    }

    private fun showState(indicator: TextView, state: Int?) {
        val (label, color) = when (state) {
            TvInputManager.INPUT_STATE_CONNECTED -> R.string.input_connected to Color.rgb(102, 245, 166)
            TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> {
                if (android.os.Build.DEVICE == "stepup") {
                    R.string.input_disconnected to Color.LTGRAY
                } else {
                    R.string.input_standby to Color.rgb(255, 207, 98)
                }
            }
            TvInputManager.INPUT_STATE_DISCONNECTED -> R.string.input_disconnected to Color.LTGRAY
            else -> R.string.input_unknown to Color.rgb(181, 210, 245)
        }
        val dot = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(dp(8), dp(8))
            setColor(color)
            setStroke(dp(1), 0x66000000)
        }
        indicator.setText(label)
        indicator.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)
        val tile = indicator.parent as View
        tile.contentDescription = getString(R.string.input_description, indicator.tag, indicator.text)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        focusedKey = savedInstanceState?.getString("focused_tile")
    }

    override fun onResume() {
        super.onResume()
        val inputs = hdmiTiles()
        val apps = appTiles()
        val snapshot = (inputs + apps).map { it.key to it.title }
        if (snapshot != displayedTiles) {
            render(inputs, apps)
            displayedTiles = snapshot
        } else {
            refreshStates()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("focused_tile", focusedKey)
        super.onSaveInstanceState(outState)
    }

    private fun hdmiTiles(): List<Tile> {
        val inputs = inputManager?.tvInputList.orEmpty().filter { it.type == TvInputInfo.TYPE_HDMI }
        val stepupPorts = listOf(2, 3, 4).mapIndexed { index, port ->
            "com.mediatek.tis/.HdmiInputService/HW$port" to "HDMI ${index + 1}"
        }.toMap()
        val labels = if (android.os.Build.DEVICE == "stepup") {
            stepupPorts + inputs.associate { it.id to (stepupPorts[it.id] ?: it.loadLabel(this).toString()) }
        } else {
            inputs.associate { it.id to it.loadLabel(this).toString() }
        }
        val ports = labels.entries.sortedBy { it.value }.map { (id, label) ->
            Tile(id, label, isHdmi = true, onClick = { launch(HdmiActivity.intent(this, id, label), label) })
        }
        val settings = Tile(
            "settings", getString(R.string.settings),
            icon = getDrawable(android.R.drawable.ic_menu_preferences),
            onClick = { launch(Intent(Settings.ACTION_SETTINGS), getString(R.string.settings)) }
        )
        val background = Tile(
            "wallpaper", getString(R.string.wallpaper),
            icon = getDrawable(android.R.drawable.ic_menu_gallery),
            onClick = { wallpaper.choose(::chooseTransparency) }
        )
        return ports + settings + background
    }

    @Deprecated("Android Activity result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == Wallpaper.REQUEST && resultCode == RESULT_OK) {
            data?.data?.let { wallpaper.importPhoto(it) }
        }
    }

    private fun appTiles(): List<Tile> {
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val collator = Collator.getInstance()
        return packageManager.queryIntentActivities(query, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { app ->
                val component = ComponentName(app.activityInfo.packageName, app.activityInfo.name)
                val label = app.loadLabel(packageManager).toString()
                val action = Intent(query).setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                Tile(
                    key = component.flattenToString(),
                    title = label,
                    icon = app.loadIcon(packageManager),
                    onClick = { launch(action, label) }
                )
            }
            .distinctBy { it.key }
            .sortedWith { first, second -> collator.compare(first.title, second.title) }
    }

    private fun chooseApps(inputs: List<Tile>, apps: List<Tile>) {
        val selected = preferences.getStringSet(SELECTION, null)
        val checked = BooleanArray(apps.size) { index ->
            selected == null || apps[index].key in selected
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.selection_title)
            .setMultiChoiceItems(apps.map { it.title }.toTypedArray(), checked) { _, index, value ->
                checked[index] = value
            }
            .setPositiveButton(R.string.save) { _, _ ->
                val keys = apps.filterIndexed { index, _ -> checked[index] }.map { it.key }.toSet()
                preferences.edit().putStringSet(SELECTION, keys).apply()
                render(inputs, apps)
            }
            .setNeutralButton(R.string.show_all) { _, _ ->
                preferences.edit().remove(SELECTION).apply()
                render(inputs, apps)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun render(inputs: List<Tile>, apps: List<Tile>) {
        indicators.clear()
        val restoreKey = focusedKey
        val selected = preferences.getStringSet(SELECTION, null)
        val visibleApps = apps.filter { selected == null || it.key in selected }
        val appRow = if (apps.isEmpty()) emptyList() else {
            val customize = Tile(
                key = "choose_apps",
                title = getString(R.string.choose_apps),
                marker = getString(R.string.selection_marker),
                onClick = { chooseApps(inputs, apps) }
            )
            visibleApps + customize
        }
        val screen = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(31, 58, 65), Color.rgb(16, 27, 35), Color.rgb(14, 24, 32))
            )
        }
        wallpaper.attach(screen)
        val layout = LinearLayout(this)
        screen.addView(layout, MATCH_PARENT, MATCH_PARENT)
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(26), dp(26), dp(26), dp(24))
        }
        layout.addView(left, LinearLayout.LayoutParams(0, MATCH_PARENT, 77f))
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            setPadding(0, 0, dp(5), dp(20))
        }
        left.addView(header, MATCH_PARENT, WRAP_CONTENT)
        header.addView(text(getString(R.string.app_name), 35f, TEXT_COLOR, true),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        header.addView(NetworkIndicator(this, ACCENT), LinearLayout.LayoutParams(dp(25), dp(25)).apply {
            marginEnd = dp(24)
        })
        header.addView(clock("EEEE, d MMMM", 17f, TEXT_COLOR))
        header.addView(clock("HH:mm", 30f, ACCENT).apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(16), 0, 0, 0)
        })
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFocusable = false
            addView(grid, MATCH_PARENT, WRAP_CONTENT)
        }
        left.addView(scroll, MATCH_PARENT, MATCH_PARENT)
        if (appRow.isEmpty()) grid.addView(text(getString(R.string.no_apps), 15f, TEXT_COLOR))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xB80B1823.toInt())
            setPadding(dp(15), dp(34), dp(15), dp(30))
        }
        layout.addView(panel, LinearLayout.LayoutParams(0, MATCH_PARENT, 23f))
        panel.addView(text(getString(R.string.inputs), 21f, ACCENT, true).apply {
            setPadding(dp(12), 0, 0, dp(10))
        })
        val views = mutableMapOf<String, View>()
        val sidebar = inputs.map { tile ->
            if (tile.key == "settings") {
                val divider = LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply {
                    setMargins(dp(10), dp(9), dp(10), dp(9))
                }
                panel.addView(View(this).apply { setBackgroundColor(0x40FFFFFF) }, divider)
            }
            val view = createTile(tile, sidebar = true)
            val params = LinearLayout.LayoutParams(MATCH_PARENT, 0, if (tile.isHdmi) 1f else 0.78f)
            panel.addView(view, params)
            views[tile.key] = view
            view
        }
        val rowHeight = dp((resources.configuration.screenHeightDp - 120) / 2)
        val rows = appRow.chunked(4).map { items ->
            val row = LinearLayout(this)
            grid.addView(row, MATCH_PARENT, rowHeight)
            repeat(4) { index ->
                val tile = items.getOrNull(index)
                val view = if (tile == null) View(this) else createTile(tile, sidebar = false)
                if (tile != null) views[tile.key] = view
                row.addView(view, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply {
                    setMargins(dp(4), dp(5), dp(4), dp(5))
                })
            }
            items.indices.map { row.getChildAt(it) }
        }
        connectFocus(rows, sidebar, scroll)
        setContentView(screen)
        refreshStates()
        val initial = views[restoreKey] ?: rows.firstOrNull()?.first() ?: sidebar.first()
        initial.requestFocus()
    }

    private fun connectFocus(rows: List<List<View>>, sidebar: List<View>, scroll: ScrollView) {
        // Remember the row when crossing into the fixed panel, including scrolled rows.
        var returnRow = 0
        rows.forEachIndexed { rowIndex, row ->
            row.forEachIndexed { column, tile ->
                tile.setOnKeyListener { _, key, event ->
                    if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                    val next = when (key) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> row.getOrNull(column - 1)
                        KeyEvent.KEYCODE_DPAD_RIGHT -> row.getOrNull(column + 1) ?: run {
                            returnRow = rowIndex
                            val upper = (tile.parent as View).y - scroll.scrollY < scroll.height / 4
                            sidebar[if (upper) 1 else minOf(3, sidebar.lastIndex)]
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> rows.getOrNull(rowIndex - 1)?.getOrNull(column)
                        KeyEvent.KEYCODE_DPAD_DOWN -> rows.getOrNull(rowIndex + 1)?.let {
                            it[column.coerceAtMost(it.lastIndex)]
                        }
                        else -> return@setOnKeyListener false
                    }
                    next?.requestFocus()
                    true
                }
            }
        }
        sidebar.forEachIndexed { index, view ->
            view.setOnKeyListener { _, key, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                val next = when (key) {
                    KeyEvent.KEYCODE_DPAD_UP -> sidebar.getOrNull(index - 1)
                    KeyEvent.KEYCODE_DPAD_DOWN -> sidebar.getOrNull(index + 1)
                    KeyEvent.KEYCODE_DPAD_LEFT -> rows.getOrNull(returnRow)?.last()
                    KeyEvent.KEYCODE_DPAD_RIGHT -> null
                    else -> return@setOnKeyListener false
                }
                next?.requestFocus()
                true
            }
        }
    }

    private fun createTile(tile: Tile, sidebar: Boolean): View {
        val utility = sidebar && !tile.isHdmi
        val container = LinearLayout(this).apply {
            id = View.generateViewId()
            orientation = if (utility) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (sidebar) Gravity.CENTER_VERTICAL else Gravity.CENTER
            isFocusable = true
            isClickable = true
            contentDescription = tile.title
            val inset = dp(if (sidebar) 12 else 4)
            setPadding(inset, dp(4), inset, dp(4))
            foreground = RippleDrawable(ColorStateList.valueOf(0x449BEBCB), null, ColorDrawable(Color.WHITE))
            background = tileBackground(false)
        }
        val size = dp(if (sidebar) 24 else 81)
        if (tile.icon != null) {
            val image = ImageView(this).apply {
                setImageDrawable(tile.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            container.addView(image, size, size)
        } else if (tile.marker != null) {
            container.addView(text(tile.marker, 42f, ACCENT).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), ACCENT, dp(4).toFloat(), dp(3).toFloat())
                    setColor(0x5510252D)
                }
            }, size, size)
        }
        val titleSize = when {
            tile.isHdmi -> 19f
            utility -> 16f
            else -> 15f
        }
        container.addView(text(tile.title, titleSize, TEXT_COLOR, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            if (!sidebar) gravity = Gravity.CENTER
            setPadding(if (utility) dp(10) else 0, if (sidebar) 0 else dp(13), 0, 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, MATCH_PARENT, WRAP_CONTENT)
        if (tile.isHdmi) {
            val indicator = text("", 13f, TEXT_COLOR).apply {
                tag = tile.title
                setPadding(0, dp(4), 0, 0)
                compoundDrawablePadding = dp(6)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            indicators[tile.key] = indicator
            container.addView(indicator)
        }
        container.setOnFocusChangeListener { view, hasFocus ->
            view.background = tileBackground(hasFocus)
            if (hasFocus) focusedKey = tile.key
        }
        container.setOnClickListener { tile.onClick() }
        return container
    }

    private fun launch(action: Intent, title: String) {
        try {
            startActivity(action)
        } catch (_: ActivityNotFoundException) {
            showLaunchError(title)
        } catch (_: SecurityException) {
            showLaunchError(title)
        }
    }

    private fun showLaunchError(title: String) {
        Toast.makeText(this, getString(R.string.open_failed, title), Toast.LENGTH_SHORT).show()
    }

    private fun chooseTransparency() {
        val levels = listOf(0, 25, 50, 75, 100)
        val current = preferences.getInt(TRANSPARENCY, 50)
        AlertDialog.Builder(this)
            .setTitle(R.string.tile_transparency)
            .setSingleChoiceItems(levels.map { "$it%" }.toTypedArray(), levels.indexOf(current)) { dialog, index ->
                preferences.edit().putInt(TRANSPARENCY, levels[index]).apply()
                dialog.dismiss()
                render(hdmiTiles(), appTiles())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun tileBackground(focused: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(12).toFloat()
        val transparency = preferences.getInt(TRANSPARENCY, 50)
        val alpha = ((100 - transparency) * 255 + 50) / 100
        setColor(if (focused) Color.argb(alpha, 36, 69, 72) else Color.argb(alpha, 32, 48, 58))
        setStroke(dp(2), if (focused) ACCENT else Color.TRANSPARENT)
    }

    private fun clock(pattern: String, size: Float, color: Int) = TextClock(this).apply {
        format12Hour = pattern
        format24Hour = pattern
        textSize = size
        setTextColor(color)
        setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
        setSingleLine()
        isFocusable = false
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

    private fun dp(size: Int) = (size * resources.displayMetrics.density + 0.5f).toInt()

    private data class Tile(
        val key: String,
        val title: String,
        val icon: Drawable? = null,
        val marker: String? = null,
        val isHdmi: Boolean = false,
        val onClick: () -> Unit
    )

    private companion object {
        const val TRANSPARENCY = "tile_transparency"
        const val SELECTION = "selected_components"
        val ACCENT = Color.rgb(155, 235, 203)
        val TEXT_COLOR = Color.rgb(247, 251, 251)
    }
}
