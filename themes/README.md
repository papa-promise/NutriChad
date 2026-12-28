# Custom themes

Copy [Minimal.json](Minimal.json), change `name` and the accent color `a`, and save the file as UTF-8. Go to Settings → Style → Theme → Import JSON. Preview the diary, calendar and food picker, then choose Apply. To revise a theme, edit the original file and import it again.

[Polar.json](Polar.json) is a sample palette. [AMOLED.json](AMOLED.json) and [Gruvbox.json](Gruvbox.json) define the built-in palettes. [All-Tokens.json](All-Tokens.json) lists every role. To change only the protein color, keep only `protein` in the colors object.

## nutrichad.theme v1

The required fields are `format`, `version`, `name`, `base` and `colors`. Choose `black` or `gruvbox` as the base. Validate keys locally against [theme.schema.json](theme.schema.json). Use sRGB values in #RRGGBB or #RRGGBBAA format. Android converts the last byte to the leading alpha byte for ARGB. Theme files contain data only. Remote resources and executable content are unsupported.

The app loads the base palette, applies shared overrides, then applies explicit component colors. Omitted roles inherit the values below.

| Key | Purpose or inherited color |
|---|---|
| bg | Background |
| card | Surface |
| line | Border |
| dim | Secondary text |
| a | Accent |
| b | Secondary accent |
| c | Warm accent |
| d | Additional accent |
| ink | Text on accent |
| text | Primary text |
| danger | Base palette |
| dangerText | Base palette |
| errorBg | Base palette |
| shadow | Base palette |
| dialogShadow | Base palette |
| scrim | Base palette |
| clear | Base palette |
| canvas | Base palette |
| illustration1 | Base palette |
| illustration2 | Base palette |
| illustration3 | Base palette |
| illustration4 | Base palette |
| illustration5 | Base palette |
| illustration6 | Base palette |
| illustration7 | Base palette |
| illustration8 | Base palette |
| illustration9 | Base palette |
| illustration10 | Base palette |
| illustration11 | Base palette |
| illustration12 | Base palette |
| illustration13 | Base palette |
| illustration14 | Base palette |
| illustration15 | Base palette |
| illustration16 | Base palette |
| illustration17 | Base palette |
| headerBg | bg |
| footerBg | bg |
| rowBg | bg |
| dialog | bg |
| field | card |
| modeBg | card |
| foodBg | card |
| groupBg | card |
| shortcutBg | card |
| summaryBg | card |
| divider | line |
| track | line |
| modeSelected | line |
| foodPlusBg | line |
| headerText | text |
| dialogText | text |
| fieldText | text |
| foodText | text |
| itemName | text |
| day | text |
| shortcutText | text |
| summaryText | text |
| errorText | text |
| hint | dim |
| portion | 65% dim mixed with 35% text for small time and serving labels |
| time | dim |
| remove | dim |
| chad | Portrait tint on the diary and shared image. Hide Chad disables both. |
| energy | a |
| remaining | a |
| active | a |
| button | a |
| focus | a |
| modeText | a |
| foodPlus | a |
| itemKcal | a |
| repeat | a |
| daySelected | a |
| dot | a |
| today | a |
| toastBg | a |
| protein | b |
| workout | b |
| groupText | b |
| fat | c |
| warning | c |
| carbs | d |
| buttonText | ink |
| activeText | ink |
| dayText | ink |
| selectedDot | ink |
| toastText | ink |

### Compose component roles

Theme JSON and the existing palette now also control the Material surfaces used
by alert dialogs, dropdowns, switches, input fields and their interactive states.
Keys use the `material` prefix, e.g. `materialSurfaceContainerHigh` for standard
alert dialogs, `materialSurfaceContainer` for menus, or `materialOutline` for
outlined controls. For each on-color specify a legible pair with its surface.
The schema lists every key and its semantic parent. The built-in base files pin
previously implicit Compose 1.3.2 dark default colors so older JSON still looks
the same. An override wins over the base; otherwise the semantic parent is used.
The chosen palette remains manual and is never selected by Android night mode.
Provider branding and user-supplied photos are deliberately not recolored.

For theme previews and changes, follow the [current-screen approval workflow](../AGENTS.md#visual-changes-baseline-prototype-approval); compare palettes on the same fixtures, not a redesigned screen.

### Android system colors (Material You)

On Android 12 and newer with system colors available, **Settings → Style →
Theme → Material You** previews Android's palette. Apply it to opt in. App
colors and Material components use the same resolved theme roles above.
NutriChad follows palette changes but keeps the light or dark appearance of
the last manually selected theme; it does not follow Android's light/dark
switch. Choosing any regular theme turns Material You off.

Material You is a device setting, not a theme JSON or a backup field. The
manually selected theme stays stored as before and is used unchanged when
system colors are unavailable, including on earlier Android versions.
