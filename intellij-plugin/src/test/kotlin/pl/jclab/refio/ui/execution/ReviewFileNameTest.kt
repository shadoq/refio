package pl.jclab.refio.ui.execution

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import javax.swing.JButton
import javax.swing.plaf.basic.BasicHTML

class ReviewFileNameTest {

    private fun shown(path: String) = JButton().also { showFileName(it, path) }

    @Test
    fun `should show markup in a file name as text instead of rendering it`() {
        val link = shown("src/<html><b>Safe.kt")

        assertEquals("<html><b>Safe.kt", link.text)
        assertNull(link.getClientProperty(BasicHTML.propertyKey))
    }

    @Test
    fun `should escape markup in the path shown in the tooltip`() {
        val tooltip = shown("<img src='http:/host/x'>/Main.kt").toolTipText

        assertFalse(tooltip.contains("<img"), tooltip)
    }

    @Test
    fun `should show hidden characters of a file name as codes`() {
        assertEquals("Main\\u202etk.exe", shown("src/Main\u202etk.exe").text)
    }

    @Test
    fun `should show an ordinary file by its name`() {
        assertEquals("Main.kt", shown("src\\app\\Main.kt").text)
    }
}
