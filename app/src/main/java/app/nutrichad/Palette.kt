package app.nutrichad

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.*
import kotlinx.serialization.json.Json

enum class Role(val parent: Role? = null) {
    bg,
    card,
    line,
    dim,
    a,
    b,
    c,
    d,
    ink,
    text,
    danger,
    dangerText,
    errorBg,
    shadow,
    dialogShadow,
    scrim,
    clear,
    canvas,
    illustration1,
    illustration2,
    illustration3,
    illustration4,
    illustration5,
    illustration6,
    illustration7,
    illustration8,
    illustration9,
    illustration10,
    illustration11,
    illustration12,
    illustration13,
    illustration14,
    illustration15,
    illustration16,
    illustration17,
    headerBg(bg),
    footerBg(bg),
    rowBg(bg),
    dialog(bg),
    field(card),
    modeBg(card),
    foodBg(card),
    groupBg(card),
    shortcutBg(card),
    summaryBg(card),
    divider(line),
    track(line),
    modeSelected(line),
    foodPlusBg(line),
    headerText(text),
    dialogText(text),
    fieldText(text),
    foodText(text),
    itemName(text),
    day(text),
    shortcutText(text),
    summaryText(text),
    errorText(text),
    hint(dim),
    portion(dim),
    time(dim),
    remove(dim),
    chad(a),
    energy(a),
    remaining(a),
    syncSuccess(a),
    active(a),
    button(a),
    focus(a),
    modeText(a),
    foodPlus(a),
    itemKcal(a),
    repeat(a),
    daySelected(a),
    dot(a),
    today(a),
    toastBg(a),
    protein(b),
    workout(b),
    groupText(b),
    fat(c),
    warning(c),
    carbs(d),
    buttonText(ink),
    activeText(ink),
    dayText(ink),
    selectedDot(ink),
    toastText(ink),
    // The existing Material bridge: independently overridable from theme JSON.
    materialPrimary(a),
    materialOnPrimary(ink),
    materialPrimaryContainer(modeSelected),
    materialOnPrimaryContainer(text),
    materialInversePrimary(a),
    materialSecondary(b),
    materialOnSecondary(ink),
    materialSecondaryContainer(card),
    materialOnSecondaryContainer(text),
    materialTertiary(c),
    materialOnTertiary(ink),
    materialTertiaryContainer(card),
    materialOnTertiaryContainer(text),
    materialBackground(bg),
    materialOnBackground(text),
    materialSurface(dialog),
    materialOnSurface(dialogText),
    materialSurfaceVariant(card),
    materialOnSurfaceVariant(dim),
    materialSurfaceTint(a),
    materialInverseSurface(text),
    materialInverseOnSurface(bg),
    materialError(danger),
    materialOnError(dangerText),
    materialErrorContainer(errorBg),
    materialOnErrorContainer(errorText),
    materialOutline(line),
    materialOutlineVariant(divider),
    materialScrim(scrim),
    materialSurfaceBright(card),
    materialSurfaceContainer(card),
    materialSurfaceContainerHigh(card),
    materialSurfaceContainerHighest(modeSelected),
    materialSurfaceContainerLow(bg),
    materialSurfaceContainerLowest(bg),
    materialSurfaceDim(bg),
}
@Immutable class Palette(private val values: Map<Role,Color>) {
    operator fun get(role: Role) = values.getValue(role)
}
val LocalPalette = staticCompositionLocalOf<Palette> { error("Missing theme") }
@Serializable data class ThemeFile(val format: String, val version: Int, val name: String,
    val base: String, val colors: Map<String,String>, @SerialName("\$schema") val schema: String? = null)
class Themes(val black: String, val gruvbox: String) {
    fun parse(source: String): ThemeFile {
        val theme = Json.decodeFromString<ThemeFile>(source)
        require(theme.format == "nutrichad.theme" && theme.version == 1) { "bad_theme" }
        require(theme.base in listOf("black","gruvbox") && theme.name.isNotBlank() && theme.name.length <= 60)
        theme.colors.forEach { (key,value) ->
            Role.valueOf(key)
            require(value.matches(Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")))
        }
        return theme
    }
    fun resolve(source: String): Palette {
        val t = parse(source)
        val colors = parse(if (t.base == "black") black else gruvbox).colors + t.colors
        fun hex(role:Role):String = colors[role.name] ?: hex(requireNotNull(role.parent))
        val resolved=Role.entries.associateWithTo(mutableMapOf()) { role ->
            val h = hex(role).drop(1)
            Color(((if (h.length == 8) h.takeLast(2) else "ff")+h.take(6)).toLong(16))
        }
        if(Role.portion.name !in colors) {
            resolved[Role.portion]=androidx.compose.ui.graphics.lerp(
                resolved.getValue(Role.dim),resolved.getValue(Role.text),0.35f)
        }
        return Palette(resolved)
    }
}

// Material components consume the same resolved JSON palette as the custom UI.
internal fun Palette.asMaterialScheme()=androidx.compose.material3.darkColorScheme(
    primary=this[Role.materialPrimary],
    onPrimary=this[Role.materialOnPrimary],
    primaryContainer=this[Role.materialPrimaryContainer],
    onPrimaryContainer=this[Role.materialOnPrimaryContainer],
    inversePrimary=this[Role.materialInversePrimary],
    secondary=this[Role.materialSecondary],
    onSecondary=this[Role.materialOnSecondary],
    secondaryContainer=this[Role.materialSecondaryContainer],
    onSecondaryContainer=this[Role.materialOnSecondaryContainer],
    tertiary=this[Role.materialTertiary],
    onTertiary=this[Role.materialOnTertiary],
    tertiaryContainer=this[Role.materialTertiaryContainer],
    onTertiaryContainer=this[Role.materialOnTertiaryContainer],
    background=this[Role.materialBackground],
    onBackground=this[Role.materialOnBackground],
    surface=this[Role.materialSurface],
    onSurface=this[Role.materialOnSurface],
    surfaceVariant=this[Role.materialSurfaceVariant],
    onSurfaceVariant=this[Role.materialOnSurfaceVariant],
    surfaceTint=this[Role.materialSurfaceTint],
    inverseSurface=this[Role.materialInverseSurface],
    inverseOnSurface=this[Role.materialInverseOnSurface],
    error=this[Role.materialError],
    onError=this[Role.materialOnError],
    errorContainer=this[Role.materialErrorContainer],
    onErrorContainer=this[Role.materialOnErrorContainer],
    outline=this[Role.materialOutline],
    outlineVariant=this[Role.materialOutlineVariant],
    scrim=this[Role.materialScrim],
    surfaceBright=this[Role.materialSurfaceBright],
    surfaceContainer=this[Role.materialSurfaceContainer],
    surfaceContainerHigh=this[Role.materialSurfaceContainerHigh],
    surfaceContainerHighest=this[Role.materialSurfaceContainerHighest],
    surfaceContainerLow=this[Role.materialSurfaceContainerLow],
    surfaceContainerLowest=this[Role.materialSurfaceContainerLowest],
    surfaceDim=this[Role.materialSurfaceDim],
)
