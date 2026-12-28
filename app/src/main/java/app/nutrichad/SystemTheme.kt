package app.nutrichad

import android.content.Context
import android.content.res.Resources
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// This choice is specific to the device and does not change the ZIP format.
internal class SystemThemePreference(context: Context) {
    private val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    var enabled: Boolean
        get() = prefs.getBoolean("material_you", false)
        set(value) { prefs.edit().putBoolean("material_you", value).apply() }
}

internal fun Palette.prefersDarkColors() = this[Role.bg].luminance() <= this[Role.text].luminance()

internal fun readSystemTheme(context: Context, dark: Boolean): Map<Role,Color>? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    return try {
        val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        // The usual primary tone is already used by kcal; use a different
        // Android tone for carbs without inventing a fourth accent palette.
        val accent = if (dark) android.R.color.system_accent1_100 else android.R.color.system_accent1_800
        systemRoles(scheme,Color(context.getColor(accent)))
    } catch (_: Resources.NotFoundException) {
        null
    } catch (_: UnsupportedOperationException) {
        null
    }
}

// Pull Android colors into theme roles before resolution, not into screen widgets.
internal fun systemRoles(s: ColorScheme, fourthAccent: Color): Map<Role,Color> = buildMap {
    fun putRoles(color: Color,vararg roles: Role) = roles.forEach { put(it,color) }
    putRoles(s.background,Role.bg,Role.headerBg,Role.footerBg,Role.rowBg,Role.canvas,Role.materialBackground)
    putRoles(s.surfaceContainerLow,Role.card,Role.field,Role.modeBg,Role.foodBg,Role.groupBg,Role.shortcutBg,Role.summaryBg,
        Role.materialSurfaceContainerLow)
    putRoles(s.outlineVariant,Role.line,Role.divider,Role.track,Role.materialOutlineVariant)
    putRoles(s.surfaceContainerHighest,Role.modeSelected,Role.foodPlusBg,Role.materialSurfaceContainerHighest)
    putRoles(s.onSurfaceVariant,Role.dim,Role.hint,Role.portion,Role.time,Role.remove,Role.materialOnSurfaceVariant)
    putRoles(s.onBackground,Role.text,Role.headerText,Role.fieldText,Role.foodText,Role.itemName,Role.day,
        Role.shortcutText,Role.summaryText,Role.materialOnBackground)
    putRoles(s.surface,Role.dialog,Role.materialSurface)
    putRoles(s.onSurface,Role.dialogText,Role.materialOnSurface)
    putRoles(s.primary,Role.a,Role.chad,Role.energy,Role.remaining,Role.syncSuccess,Role.active,Role.button,Role.focus,
        Role.modeText,Role.foodPlus,Role.itemKcal,Role.repeat,Role.daySelected,Role.dot,Role.today,Role.toastBg,Role.materialPrimary)
    putRoles(s.onPrimary,Role.ink,Role.buttonText,Role.activeText,Role.dayText,Role.selectedDot,Role.toastText,Role.materialOnPrimary)
    putRoles(s.secondary,Role.b,Role.protein,Role.workout,Role.groupText,Role.materialSecondary)
    putRoles(s.tertiary,Role.c,Role.fat,Role.warning,Role.materialTertiary)
    putRoles(fourthAccent,Role.d,Role.carbs)
    putRoles(s.error,Role.danger,Role.materialError)
    putRoles(s.onError,Role.dangerText,Role.materialOnError)
    putRoles(s.errorContainer,Role.errorBg,Role.materialErrorContainer)
    putRoles(s.onErrorContainer,Role.errorText,Role.materialOnErrorContainer)
    putRoles(s.primaryContainer,Role.materialPrimaryContainer)
    putRoles(s.onPrimaryContainer,Role.materialOnPrimaryContainer)
    putRoles(s.inversePrimary,Role.materialInversePrimary)
    putRoles(s.onSecondary,Role.materialOnSecondary)
    putRoles(s.secondaryContainer,Role.materialSecondaryContainer)
    putRoles(s.onSecondaryContainer,Role.materialOnSecondaryContainer)
    putRoles(s.onTertiary,Role.materialOnTertiary)
    putRoles(s.tertiaryContainer,Role.materialTertiaryContainer)
    putRoles(s.onTertiaryContainer,Role.materialOnTertiaryContainer)
    putRoles(s.surfaceVariant,Role.materialSurfaceVariant)
    putRoles(s.surfaceTint,Role.materialSurfaceTint)
    putRoles(s.inverseSurface,Role.materialInverseSurface)
    putRoles(s.inverseOnSurface,Role.materialInverseOnSurface)
    putRoles(s.outline,Role.materialOutline)
    putRoles(s.scrim,Role.materialScrim)
    putRoles(s.surfaceBright,Role.materialSurfaceBright)
    putRoles(s.surfaceContainer,Role.materialSurfaceContainer)
    putRoles(s.surfaceContainerHigh,Role.materialSurfaceContainerHigh)
    putRoles(s.surfaceContainerLowest,Role.materialSurfaceContainerLowest)
    putRoles(s.surfaceDim,Role.materialSurfaceDim)
}

internal fun Themes.withSystemRoles(source: String, roles: Map<Role,Color>?): String {
    if (roles.isNullOrEmpty()) return source
    val fallback = parse(source)
    val overrides = roles.mapKeys { it.key.name }.mapValues {
        val argb = it.value.toArgb().toUInt().toString(16).padStart(8,'0')
        // The file format stores alpha last, not Android ARGB.
        "#"+argb.takeLast(6)+argb.take(2).takeUnless { alpha -> alpha=="ff" }.orEmpty()
    }
    return Json.encodeToString(fallback.copy(colors=fallback.colors+overrides))
}
