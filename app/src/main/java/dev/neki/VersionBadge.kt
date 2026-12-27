package dev.neki

import androidx.compose.foundation.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

private val notes = listOf(
    "2.0.19" to "Слова «приступай», «запускай» и «выпускай» сохраняют последнюю букву. Длинные свайпы лучше сохраняют развороты. Курсор и выделение меньше реагируют на дрожание пальца у границы шага.",
    "2.0.18" to "Подсказки обновляются во время непрерывной печати. Максимальный режим запускает поиск раньше. Исправления и варианты слова используют общий поиск.",
    "2.0.17" to "Локальное обучение учитывает выбранные подсказки и фразы из трёх слов. После двух отмен одной автозамены в разных сеансах она перестаёт срабатывать автоматически.",
    "2.0.16" to "Исправления коротких слов на русском и английском, точнее свайпы и короткие касания между рядами.",
    "2.0.15" to "Во время свайпа над клавишами появляется предполагаемое слово. Предпросмотр можно отключить отдельно от следа.",
    "2.0.14" to "Продолжения фраз на русском и английском, приоритет частых слов при обучении, повторы при свайпе и фон дополнительных символов в цвет клавиш.",
    "2.0.13" to "По 60 000 слов и форм для русского и английского. Исправления учитывают устойчивые фразы. После свайпа сразу добавляется пробел, который можно отключить в настройках ввода.",
    "2.0.11" to "При неточном свайпе Neki подбирает похожее слово или вводит буквы по траектории. Улучшено различение «появилось» и «появились».",
    "2.0.10" to "Нераспознанный свайп больше не вводит первую букву. Добавлены исправления двух раздельных опечаток в длинных словах и пропущенных пробелов в частых фразах.",
    "2.0.9" to "Поиск ведёт к конкретной настройке и подсвечивает её. Свайп-ввод лучше распознаёт сглаженные повороты и случайное движение при отпускании.",
    "2.0.8" to "Улучшены исправления в начале и конце слова на кириллице и английском. Отменённая замена больше не повторяется в том же сеансе ввода.",
    "2.0.7" to "Кириллица и английский получили расширенную проверку опечаток. Пробел вычисляет пример, а удаление возвращает исходную запись.",
    "2.0.6" to "Автоисправление по пробелу включено по умолчанию. Улучшены нажатия на подсказки и расчёты внутри сообщений.",
    "2.0.5" to "Бережнее расходуется память при загрузке словарей. После очистки кэша клавиатура восстанавливает подсказки и свайп-ввод. Исправлены выбор подсказки при быстрой печати и вставка макросов в редакторах с мгновенным обновлением курсора.",
    "2.0.4" to "Макросы работают с / и без него. Сразу после раскрытия удаление возвращает команду. Запоминается последняя раскладка, улучшены пробелы и регистр после скобок и кавычек.",
    "2.0.3" to "Уточнение касаний у края буквы, Shift, удаления и пробела. Shift срабатывает по порядку касаний двух пальцев. Пороги жестов настраиваются отдельно.",
    "2.0.2" to "Подсказки и словари требуют меньше памяти. Обучение обрабатывается в фоне. Тест задержки показывает время в очереди, на клавише и в редакторе.",
    "2.0.1" to "Исправлен порядок удаления и ввода двумя пальцами. Движение внутри буквы реже запускает свайп. Вибрация и звук обрабатываются отдельно от ввода.",
    "2.0" to "Стабильная версия для Android 8.0 и новее. Восемь языков, подсказки на двух языках, быстрые темы и шаблоны, жесты и раздельная клавиатура.",
    "1.25" to "Задержанные касания больше не вызывают ложное удержание. Загрузка словаря не сбрасывает жест. В окне версии можно проверить подпись APK.",
    "1.25-rc2" to "Защита буфера в приватных полях, вставка длинного текста одной операцией и сохранение цветов старых тем.",
    "1.25-rc1" to "Проверяем клавиатуру от Android 8 до Android 16, перенос буфера и настроек при обновлении, вставку больших текстов с эмодзи.",
    "1.24" to "Раздельная клавиатура для широких экранов, свайпы вверх с пяти служебных клавиш, выделение жестом и переходы по словам.",
    "1.23" to "Быстрые темы и шаблоны, шесть шрифтов, шесть форм и шесть готовых тем. Для каждого угла можно выбрать дугу или срез. Новые частицы и движение «Вихрь».",
    "1.22" to "В «Языках» появились подсказки второго словаря. Улучшены исправления в знакомых фразах и обработка свайпов. В казахском словаре теперь 7 807 слов.",
    "1.21.1" to "Корни, логарифмы, степени, факториалы и тригонометрия в подсказках. Горизонтальные ряды немного выше.",
    "1.21" to "Свои макросы и шаблоны в разделе «Ввод». Расчёты в подсказках. Компактная горизонтальная клавиатура.",
    "1.20.3" to "Проверка подписи всех вариантов APK. После однократной настройки постоянного ключа у владельца проекта обновления с той же подписью сохраняют данные.",
    "1.20.2" to "Свайп-ввод, заглавные буквы и пробелы после знаков работают в текстовых чатах с запретом обучения или подсказок. Личный словарь в таких полях отключён.",
    "1.20.1" to "В «Нажатиях» можно отключить перелистывание раскладок. Сразу после свайпа клавиша удаления убирает слово целиком. Настройка находится в разделе «Ввод».",
    "1.20" to "Конструктор тем с черновиком, выбором цветов по клавиатуре, сравнением и проверкой контраста. Собирайте оформление из нескольких тем. Добавлено шесть новых стилей.",
    "1.19.1" to "Крупные клавиши для номеров телефона, PIN и чисел. В инструментах появилась цифровая клавиатура. Скорость перелистывания можно менять в разделе «Нажатия».",
    "1.19" to "Переводчик в инструментах. Введите фразу или возьмите выделенный текст. На Android 12+ перевод в клавиатуре доступен при поддержке языковой пары системой. В версии Online можно подключить DeepL в разделе «Ввод».",
    "1.18.1" to "Свежие скриншоты появляются прямо над клавишами. Включите «Снимки экрана в клавиатуре» в разделе «Ввод» и разрешите доступ ко всем фото.",
    "1.18" to "Буфер обмена с редактором, папками, избранным и автоочисткой. Настройте мини-превью, сохранение фото и импорт снимков экрана в разделе ввода.",
    "1.17" to "Перетаскивание инструментов, правка текста, плавающая клавиатура и настройка ширины для одной руки. В разделе «Панель» можно отдельно настроить горизонтальную ориентацию.",
    "1.16" to "Умный ввод и языки. Восемь раскладок с редактором, свайпом и локальными словарями. Три уровня автоисправления, замена ошибочной раскладки RU ↔ EN и обучение парам слов.",
    "1.14.3" to "В разделе «Скорость» появился локальный измеритель задержки от касания до изменения текста. Он работает только в тестовом поле.",
    "1.14.2" to "Короткий свайп по пробелу двигает курсор, быстрый длинный меняет язык. Улучшены распознавание длинных росчерков, удаление слов и отрисовка частиц.",
    "1.14.1" to "Две обновлённые страницы символов и непрерывная лента эмодзи «Все». Частицы плавно затухают даже при быстром наборе и у краёв клавиатуры.",
    "1.14" to "Новые формы клавиш и редактор углов, 21 новый стиль и 12 дополнительных шрифтов. Анимированные фоны, смешивание частиц и настройка их движения.",
    "1.13" to "По 50 тысяч слов на язык, улучшенный свайп, ввод двумя пальцами и отдельные настройки пробелов. Удаление отменяет автоисправление и после знаков препинания.",
    "1.12.1" to "Исправлена работа автозаглавных. В настройках ввода появился автоматический пробел после запятой.",
    "1.12" to "Частицы из своих картинок, новые формы клавиш и темы. В меню инструментов появились шрифты и избранное.",
    "1.11.1" to "Буквы без альтернатив вводятся при касании в сбалансированном режиме с отключённым свайпом.",
    "1.11" to "Живой предпросмотр цвета и сохранение тем из любой вкладки студии.",
    "1.10.1" to "При быстром наборе клавиатура реже обращается к редактору.",
    "1.10" to "Расширенные словари, улучшенный свайп и локальное обучение.",
    "1.9.1" to "Настройка цвета в HSV и RGB, точный угол градиента и миниатюры тем."
)

@Composable
internal fun VersionBadge() {
    var opened by rememberSaveable { mutableStateOf(false) }
    Surface(onClick = { opened = true },shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(BuildConfig.VERSION_NAME,Modifier.padding(horizontal = 14.dp,vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge)
    }
    if (!opened) return
    val photos = listOf(R.drawable.chelsea to "Челси · Stefan van der Walt",R.drawable.rocket to "DSCOVR · SpaceX",
        R.drawable.hubble_deep_field to "Hubble eXtreme Deep Field · NASA")
    var taps by remember { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    AlertDialog(onDismissRequest = { opened = false },title = {
        Row {
            Image(painterResource(R.drawable.neki),"Neki",Modifier.size(44.dp).clickable {
                taps++
                if (taps >= 5) selected = photos.indices.filter { it != selected }.random()
            })
            Text("Что нового",Modifier.padding(start = 12.dp,top = 6.dp))
        }
    },text = {
        if (selected >= 0) {
            val (photo,title) = photos[selected]
            Column {
                Image(painterResource(photo),title,Modifier.fillMaxWidth().heightIn(max = 260.dp)
                    .clip(RoundedCornerShape(22.dp)).clickable { selected = -1 })
                Text(title,Modifier.padding(top = 8.dp),style = MaterialTheme.typography.labelMedium)
            }
        } else Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SigningDetails()
            notes.forEach { (version,description) ->
                SectionTitle("Neki $version")
                Text(description)
            }
        }
    },confirmButton = { TextButton({ opened = false }) { Text("Закрыть") } })
}

@Suppress("DEPRECATION")
private fun Context.installedCertificate(): String? {
    val signatures = if (Build.VERSION.SDK_INT >= 28) {
        packageManager.getPackageInfo(packageName,PackageManager.GET_SIGNING_CERTIFICATES)
            .signingInfo?.apkContentsSigners
    } else packageManager.getPackageInfo(packageName,PackageManager.GET_SIGNATURES).signatures
    val signature = signatures?.singleOrNull() ?: return null
    return MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
        .joinToString("") { "%02x".format(it.toInt() and 255) }
}

@Composable
private fun SigningDetails() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Скрыть подпись" else "Проверить подпись APK")
    }
    if (!expanded) return
    val ctx = LocalContext.current.applicationContext
    val certificate by rememberLoaded<String?>(null,ctx) {
        withContext(Dispatchers.IO) {
            runCatching { ctx.installedCertificate() }.getOrNull() ?: "Сертификат недоступен"
        }
    }
    Text("Neki ${BuildConfig.VERSION_NAME} · ${BuildConfig.BUILD_TYPE}")
    Text("SHA-256 сертификата",style = MaterialTheme.typography.labelLarge)
    SelectionContainer {
        Text(certificate ?: "Читаем сертификат…",style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace)
    }
    Text("Сравните отпечаток со строкой «SHA-256 сертификата» в GitHub Actions. При разных подписях Android отклонит обновление. До удаления сохраните копию в разделе «Перенос». История буфера в неё не входит.",
        style = MaterialTheme.typography.bodySmall)
}
