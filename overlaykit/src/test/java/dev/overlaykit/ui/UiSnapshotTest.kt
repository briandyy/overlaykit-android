package dev.overlaykit.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import dev.overlaykit.DropdownHandle
import dev.overlaykit.LabelStyle
import dev.overlaykit.MultiSelectHandle
import dev.overlaykit.NumberHandle
import dev.overlaykit.OverlaySdk
import dev.overlaykit.ColorHandle
import dev.overlaykit.core.Appearance
import dev.overlaykit.core.Availability
import dev.overlaykit.core.BindingKind
import dev.overlaykit.core.Capability
import dev.overlaykit.core.ChangeRequest
import dev.overlaykit.core.EngineAdapter
import dev.overlaykit.core.EngineListener
import dev.overlaykit.core.Option
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Renders the real overlay Views (no mock-ups) onto a phone-sized canvas so the layout,
 * density and screen coverage can be reviewed as images. Output: build/snapshots/\*.png
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class UiSnapshotTest {
    private class StaticAdapter(val enabledOn: Boolean = true) : EngineAdapter {
        override val displayName = "Simulated adapter"
        override val isSimulated = true
        var listener: EngineListener? = null
        override fun connect(listener: EngineListener) { this.listener = listener; listener.onConnectionChanged(true) }
        override fun disconnect() {}
        override fun capabilities() = mapOf(
            "enabled" to Capability(Availability.AVAILABLE), "amount" to Capability(Availability.AVAILABLE),
            "quality" to Capability(Availability.AVAILABLE), "accent" to Capability(Availability.AVAILABLE),
            "mode" to Capability(Availability.AVAILABLE), "count" to Capability(Availability.AVAILABLE),
            "layers" to Capability(Availability.AVAILABLE), "locked" to Capability(Availability.UNAVAILABLE, "Locked by host"),
            "fps" to Capability(Availability.AVAILABLE),
        )
        override fun submit(request: ChangeRequest) {}
        override fun requestSnapshot() {
            listener?.onSnapshot(mapOf("enabled" to enabledOn, "amount" to 64.0, "quality" to "high", "accent" to "#4C8DFFFF",
                "mode" to "auto", "count" to 3.0, "layers" to listOf("grid", "layer3"), "locked" to false, "fps" to false))
        }
    }

    private lateinit var amount: NumberHandle
    private lateinit var quality: DropdownHandle
    private lateinit var layers: MultiSelectHandle
    private lateinit var accent: ColorHandle

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun build(scheme: String, enabledOn: Boolean = true): OverlaySdk {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Render final frames, not mid-transition ones.
        android.provider.Settings.Global.putFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val sdk = OverlaySdk.create(ctx, StaticAdapter(enabledOn))
        sdk.setAppearance(Appearance(schemeId = scheme))
        val main = sdk.window("main", "Control workspace")
        val d = main.tab("display", "Display")
        val g = d.section("general", "General")
        val enabled = g.toggle("enabled", "Enable setting")
        amount = g.slider("amount", "Amount", 0, 100, 50, step = 1, unit = "%")
        amount.requires(enabled)
        quality = g.dropdown("quality", "Quality", listOf(Option("low", "Low"), Option("medium", "Medium"),
            Option("high", "High", description = "Uses more resources")), selectedId = "medium")
        g.segmented("mode", "Mode", listOf(Option("auto", "Auto"), Option("manual", "Manual"), Option("off", "Off")), "auto")
        g.stepper("count", "Count", 0, 10, 3)
        val more = d.section("more", "More")
        accent = more.colorPicker("accent", "Accent color", 0xFF6AA7F0.toInt(), alphaEnabled = true)
        layers = more.multiSelect("layers", "Layers", (1..12).map { Option(if (it == 1) "grid" else "layer$it", if (it == 1) "Grid" else "Layer $it") })
        more.toggle("fps", "Show FPS meter", description = "Reads frame timing from the host")
        more.toggle("locked", "Locked feature")
        more.button("reset", "Restore defaults", confirmVerb = "Restore")
        val p = main.tab("prefs", "Preferences").section("ui", "This device only")
        p.textInput("name", "Panel name", hint = "Not set")
        p.numberInput("refresh", "Refresh interval", 0.5, 10, 2, step = 0.5, unit = "s", binding = BindingKind.LOCAL)
        main.tab("json", "From JSON").section("s", "").label("l", "Loaded from schema", LabelStyle.SECONDARY)
        main.tab("harness", "Harness")
        main.miniWindow { add(enabled); add(amount); add(quality); add(accent) }
        sdk.start()
        idle()
        idle()
        return sdk
    }

    private fun out(name: String) = File("build/snapshots").apply { mkdirs() }.resolve(name)

    /** Draws a neutral "host app" so screen coverage is visible. */
    private fun phone(light: Boolean): Pair<Bitmap, Canvas> {
        val dm = ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics
        val bmp = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(if (light) 0xFFE9E7E2.toInt() else 0xFF2B3440.toInt())
        val p = Paint().apply { color = if (light) 0xFFD5D2CB.toInt() else 0xFF3A4555.toInt() }
        var y = 140f
        while (y < bmp.height) {
            c.drawRoundRect(48f, y, bmp.width - 48f, y + 180f, 24f, 24f, p)
            y += 230f
        }
        return bmp to c
    }

    private fun layoutRoot(v: View, width: Int, maxHeight: Int) {
        v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun drawAt(c: Canvas, v: View, x: Int, y: Int) {
        c.save()
        c.translate(x.toFloat(), y.toFloat())
        v.draw(c)
        c.restore()
    }

    private fun save(bmp: Bitmap, name: String) {
        FileOutputStream(out(name)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun findByDescription(v: View, text: String): View? {
        if (v.contentDescription?.toString()?.startsWith(text) == true) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findByDescription(v.getChildAt(i), text)?.let { return it }
        return null
    }

    private lateinit var sdk: OverlaySdk

    private fun renderMain(scheme: String, light: Boolean, name: String, before: (MainWindowView) -> Unit = {}) {
        sdk = build(scheme)
        val main = MainWindowView(sdk, sdk.mainWindow()!!)
        val root = main.rootView
        val width = main.params.width
        layoutRoot(root, width, (root as OverlayRoot).maxHeightPx)
        before(main)
        idle()
        layoutRoot(root, width, root.maxHeightPx)
        val (bmp, c) = phone(light)
        drawAt(c, root, main.params.x, main.params.y)
        save(bmp, name)
        assertTrue(out(name).length() > 0)
    }

    @Test fun mainDark() = renderMain("graphite", false, "01_main_dark.png")
    @Test fun mainLight() = renderMain("paper", true, "02_main_light.png")

    @Test fun dropdownMenu() = renderMain("graphite", false, "03_dropdown_menu_dark.png") { m ->
        val row = findByDescription(m.rootView, "Quality")!!
        m.panelController.optionPicker(quality, row)
    }

    @Test fun numberPage() = renderMain("graphite", false, "04_number_page_dark.png") { m ->
        m.panelController.numberEditor(amount)
    }

    @Test fun numberPageLight() = renderMain("paper", true, "04b_number_page_light.png") { m ->
        m.panelController.numberEditor(amount)
    }

    @Test fun textPage() = renderMain("graphite", false, "04c_text_page_dark.png") { m ->
        MainUiMemory.selectedTab = "prefs"
        m.onTabsChanged()
        m.panelController.textEditor(sdk.find("name") as dev.overlaykit.TextHandle)
        MainUiMemory.selectedTab = null
    }

    @Test fun multiPageDark() = renderMain("graphite", false, "05b_multiselect_page_dark.png") { m ->
        m.panelController.multiPicker(layers)
    }

    @Test fun multiPage() = renderMain("paper", true, "05_multiselect_page_light.png") { m ->
        m.panelController.multiPicker(layers)
    }

    @Test fun colorPage() = renderMain("graphite", false, "06_color_page_dark.png") { m ->
        m.panelController.colorPicker(accent)
    }

    @Test fun statesFull() {
        val sdk = build("graphite", enabledOn = false)
        sdk.find("count")?.let { (it as NumberHandle).requestValue(5.0) }
        idle()
        val main = MainWindowView(sdk, sdk.mainWindow()!!)
        val root = main.rootView as OverlayRoot
        root.maxHeightPx = 4000
        layoutRoot(root, main.params.width, 4000)
        val bmp = Bitmap.createBitmap(main.params.width + 80, root.measuredHeight + 80, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF2B3440.toInt())
        drawAt(c, root, 40, 40)
        save(bmp, "09_states_full_dark.png")
    }

    @Test fun panelPage() = renderMain("paper", true, "10_panel_settings_light.png") { m ->
        val more = findByDescription(m.rootView, "More options")!!
        more.performClick()
    }

    @Test fun miniDropdown() {
        val sdk = build("paper")
        val mini = MiniWindowView(sdk)
        val mr = mini.rootView as OverlayRoot
        layoutRoot(mr, mini.params.width, mr.maxHeightPx)
        val row = findByDescription(mr, "Quality")!!
        row.performClick()
        idle()
        layoutRoot(mr, mini.params.width, mr.maxHeightPx)
        val (bmp, c) = phone(true)
        drawAt(c, mr, mini.params.x, mini.params.y)
        save(bmp, "11_mini_dropdown_light.png")
    }

    @Test fun shortTabMenuDoesNotGrowWindow() {
        val sdk = build("graphite")
        val main = MainWindowView(sdk, sdk.mainWindow()!!)
        val root = main.rootView as OverlayRoot
        MainUiMemory.selectedTab = "prefs"
        main.onTabsChanged()
        layoutRoot(root, main.params.width, root.maxHeightPx)
        val before = root.measuredHeight
        val row = findByDescription(root, "Panel name")!!
        main.panelController.showMenu(row, listOf(MenuItem("One") {}, MenuItem("Two") {}))
        layoutRoot(root, main.params.width, root.maxHeightPx)
        val (bmp, c) = phone(false)
        drawAt(c, root, main.params.x, main.params.y)
        save(bmp, "12_short_tab_menu_dark.png")
        MainUiMemory.selectedTab = null
        assertTrue("window grew from $before to ${root.measuredHeight}", root.measuredHeight <= before)
    }

    @Test fun miniAndBubble() {
        val sdk = build("graphite")
        val mini = MiniWindowView(sdk)
        val bubble = BubbleWindow(sdk)
        val (bmp, c) = phone(false)
        val mr = mini.rootView as OverlayRoot
        layoutRoot(mr, mini.params.width, mr.maxHeightPx)
        drawAt(c, mr, mini.params.x, mini.params.y)
        val br = bubble.rootView
        layoutRoot(br, bubble.params.width, bubble.params.height)
        drawAt(c, br, bubble.params.x, bubble.params.y + 900)
        save(bmp, "07_mini_and_bubble_dark.png")
    }

    @Test fun miniLight() {
        val sdk = build("paper")
        val mini = MiniWindowView(sdk)
        val (bmp, c) = phone(true)
        val mr = mini.rootView as OverlayRoot
        layoutRoot(mr, mini.params.width, mr.maxHeightPx)
        drawAt(c, mr, mini.params.x, mini.params.y)
        save(bmp, "08_mini_light.png")
    }

    // --- Layers for the README animation (transparent background, one window each) -----------

    private fun layer(v: View, width: Int, maxHeight: Int, name: String) {
        layoutRoot(v, width, maxHeight)
        val bmp = Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val f = File("build/demo").apply { mkdirs() }.resolve(name)
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun mainLayer(name: String, before: (MainWindowView) -> Unit = {}) {
        sdk = build("paper")
        val main = MainWindowView(sdk, sdk.mainWindow()!!)
        val root = main.rootView as OverlayRoot
        layoutRoot(root, main.params.width, root.maxHeightPx)
        before(main)
        idle()
        layer(root, main.params.width, root.maxHeightPx, name)
    }

    @Test fun demoLayers() {
        mainLayer("a_main.png")
        mainLayer("b_dropdown.png") { m ->
            m.panelController.optionPicker(quality, findByDescription(m.rootView, "Quality")!!)
        }
        mainLayer("c_number.png") { m -> m.panelController.numberEditor(amount) }
        mainLayer("d_number_80.png") { m ->
            m.panelController.numberEditor(amount)
            amount.setDraftValue(80.0)
        }
        mainLayer("e_color.png") { m -> m.panelController.colorPicker(accent) }

        val s = build("paper")
        val mini = MiniWindowView(s)
        val mr = mini.rootView as OverlayRoot
        layer(mr, mini.params.width, mr.maxHeightPx, "f_mini.png")
        val bubble = BubbleWindow(s)
        layer(bubble.rootView, bubble.params.width, bubble.params.height, "g_bubble.png")
    }
}
