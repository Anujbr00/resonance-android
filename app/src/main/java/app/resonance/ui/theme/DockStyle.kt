package app.resonance.ui.theme

enum class DockStyle(val key: String, val label: String, val subtitle: String) {
    Solid("solid", "Solid", "Opaque matte dock surface"),
    Frosted("frosted", "Frosted", "Soft matte blur behind the dock"),
    LiquidGlass("liquid_glass", "Liquid glass", "Translucent optical glass with specular rim");

    companion object {
        fun fromKey(key: String?): DockStyle =
            entries.firstOrNull { it.key == key } ?: LiquidGlass
    }
}
