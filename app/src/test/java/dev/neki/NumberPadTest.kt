package dev.neki

import android.text.InputType
import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.*
import org.junit.Test

class NumberPadTest {
    @Test fun useFieldClassBeforeCheckingFlags() {
        assertNull(Pad.forInput(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS))
        assertNull(Pad.forInput(InputType.TYPE_NULL))
        assertEquals(Pad.PHONE,Pad.forInput(InputType.TYPE_CLASS_PHONE))
        val number = InputType.TYPE_CLASS_NUMBER
        val signed = number or InputType.TYPE_NUMBER_FLAG_SIGNED
        assertEquals(Pad.INTEGER,Pad.forInput(number))
        assertEquals(Pad.SIGNED,Pad.forInput(signed))
        assertEquals(Pad.DECIMAL,Pad.forInput(number or InputType.TYPE_NUMBER_FLAG_DECIMAL))
        assertEquals(Pad.SIGNED_DECIMAL,Pad.forInput(signed or InputType.TYPE_NUMBER_FLAG_DECIMAL))
        assertEquals(Pad.PIN,Pad.forInput(signed or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
    }

    @Test fun fieldsShowOnlyAllowedSeparators() {
        for (pad in Pad.entries) {
            val rows = pad.rows(false,",")
            assertEquals(4,rows.size)
            val labels = rows.flatten()
            assertEquals(('0'..'9').map { it.toString() },labels.filter { it.singleOrNull()?.isDigit() == true }.sorted())
            assertEquals(pad == Pad.MANUAL || pad == Pad.DECIMAL || pad == Pad.SIGNED_DECIMAL,"," in labels)
            if (pad == Pad.INTEGER || pad == Pad.PIN) assertEquals(12,labels.size)
        }
    }

    @Test fun manualMathIsSeparateFromPhone() {
        for (sep in listOf(".",",")) {
            val keys = Pad.MANUAL.rows(false,sep).flatten()
            assertTrue(keys.containsAll(listOf(sep,"+","-","*","/","(",")")))
            assertFalse("(" in Pad.PHONE.rows(false,sep).flatten())
        }
    }

    @Test fun dialControlsProduceDialStrings() {
        val keys = Pad.PHONE.rows(true,".").flatten()
        assertTrue(keys.containsAll(listOf("*","#","123","N","Пауза","Ждать")))
        assertEquals("7,3;4",listOf("7","Пауза","3","Ждать","4").joinToString("",transform = ::padValue))
    }

    @Test fun upgradePreservesPinsAndTiming() {
        val old = Tool.entries.takeWhile { it != Tool.NUMPAD }.reversed()
        val input = mutablePreferencesOf(toolbarOrder to old.encoded(),pageTime to 230)
        val restored = Backup.decode(Backup.encode(input))
        assertEquals(old + Tool.NUMPAD + Tool.MACROS + Tool.THEMES,toolSequence(restored[toolbarOrder]))
        assertEquals(230,restored.panelDuration)
        restored[panelMotion] = false
        assertEquals(0,restored.panelDuration)
    }
}
