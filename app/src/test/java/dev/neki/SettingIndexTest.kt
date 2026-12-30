package dev.neki

import org.junit.Assert.*
import org.junit.Test

class SettingIndexTest {
    @Test fun aliasesLeadToIndividualControls() {
        for ((query,title) in mapOf(
            "автозамена" to "Автоисправление",
            "отразить" to "Форма",
            "шеврон" to "Форма",
            "линза" to "Форма",
            "капсула" to "Служебные клавиши",
            "рябь" to "Отклик на касание",
            "орбита" to "Отклик на касание",
            "по диагонали" to "Связать углы",
            "ветер" to "Ветер частиц",
            "время нажатия" to "Время нажатия",
            "скриншоты" to "Снимки экрана в клавиатуре",
            "запятой" to "Пробел после запятой",
            "КАЛЬКУЛЯТОР  пробел" to "Вычислять по пробелу",
            "вверх глобус" to "Свайп вверх · Глобус",
            "размер частиц" to "Размер частиц",
            "украинский" to "Українська",
            "макросы" to "Создать макрос"
        )) assertEquals(query,title,searchSettings(query).first().title)
        assertTrue(searchSettings("незнакомаяфункция").isEmpty())
        assertTrue(searchSettings("   ").isEmpty())
    }

    @Test fun searchSelectsTheCorrectShapeAndFontTabs() {
        assertEquals("Ушки",searchSettings("ушки").first().anchor)
        listOf("Пробел","Enter","Удаление").forEachIndexed { index,title ->
            val hit = searchSettings("Форма · $title").first()
            assertEquals(Page.KEYS,hit.page)
            assertEquals(index+1,hit.tab)
            assertEquals("Служебные клавиши",hit.anchor)
        }
        assertEquals(2,searchSettings("размер текста интерфейса").first().tab)
    }

    @Test fun subpagesAndHiddenControlsHaveDestinations() {
        assertEquals(2,searchSettings("непрозрачность фона").first().tab)
        assertEquals(1,searchSettings("размер подсказок").first().tab)
        assertEquals(1,searchSettings("нижний отступ").first().tab)
        assertEquals(listOf("Вибрация"),searchSettings("сила вибрации").first().parents)
        for (hit in settingsCatalog) {
            assertTrue(hit.title,hit in searchSettings(hit.title))
            assertTrue(hit.title,hit.anchor.isNotBlank())
        }
    }
}
