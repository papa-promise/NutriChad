package app.nutrichad

import android.content.Context

// Unit identifiers are part of the v1 backup contract.
fun Context.unitName(id: String) = if (id.startsWith("named:")) id.removePrefix("named:") else (resources.getStringArray(R.array.units) + resources.getStringArray(R.array.more_units))[units.indexOf(id)]

fun Context.problem(error: Exception, fallback: Int): String {
    val code = error.message.orEmpty()
    return when (code.substringBefore(':')) {
        "cancelled" -> getString(R.string.cancelled)
        "occupied" -> getString(R.string.occupied)
        "too_large" -> getString(R.string.too_large)
        "bad_theme" -> getString(R.string.bad_theme)
        "copy_space" -> getString(R.string.copy_space,code.substringAfter(':'))
        "restore_space" -> getString(R.string.restore_space,code.substringAfter(':'))
        else -> getString(fallback)
    }
}

fun Context.localized(value: String) =
    if (resources.configuration.locales[0].language == "ru") value.replace('.', ',')
    else value.replace(',', '.')
