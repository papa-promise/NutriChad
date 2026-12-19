# Своя тема за минуту

Скопируй Minimal.json. Поменяй name и цвет a, сохрани файл в UTF-8. Открой настройки → Тема → импорт JSON. Посмотри результат и нажми «Применить». Для следующего изменения поправь файл снаружи и снова импортируй.

Polar.json показывает готовую палитру. AMOLED.json и Gruvbox.json содержат встроенные палитры. All-Tokens.json перечисляет все переменные прототипа с явными значениями. Для наследования убери ненужные строки из colors. Например, оставь только protein, чтобы изменить один показатель.

## Контракт nutrichad.theme v1

Обязательны format, version, name, base и colors. База black или gruvbox. В colors разрешены только ключи схемы. Цвет в sRGB, #RRGGBB либо #RRGGBBAA, прозрачность в конце. На Android при преобразовании в ARGB перенеси последний байт в начало. Файл содержит только данные. Сетевые загрузки и исполнение кода исключены. Проверять локально по theme.schema.json.

Сначала берётся база, затем применяются переопределения общей палитры, затем роли компонентов. Явное значение роли имеет высший приоритет. Отсутствующая роль получает цвет из таблицы.

| Ключ | Назначение или источник |
|---|---|
| bg | Фон |
| card | Поверхность |
| line | Граница |
| dim | Вторичный текст |
| a | Акцент |
| b | Второй акцент |
| c | Тёплый акцент |
| d | Дополнительный акцент |
| ink | Текст на акценте |
| text | Основной текст |
| danger | Базовая палитра |
| dangerText | Базовая палитра |
| errorBg | Базовая палитра |
| shadow | Базовая палитра |
| dialogShadow | Базовая палитра |
| scrim | Базовая палитра |
| clear | Базовая палитра |
| canvas | Базовая палитра |
| illustration1 | Базовая палитра |
| illustration2 | Базовая палитра |
| illustration3 | Базовая палитра |
| illustration4 | Базовая палитра |
| illustration5 | Базовая палитра |
| illustration6 | Базовая палитра |
| illustration7 | Базовая палитра |
| illustration8 | Базовая палитра |
| illustration9 | Базовая палитра |
| illustration10 | Базовая палитра |
| illustration11 | Базовая палитра |
| illustration12 | Базовая палитра |
| illustration13 | Базовая палитра |
| illustration14 | Базовая палитра |
| illustration15 | Базовая палитра |
| illustration16 | Базовая палитра |
| illustration17 | Базовая палитра |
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
| portion | dim |
| time | dim |
| remove | dim |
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
