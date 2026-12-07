package dev.kensa.plugin.intellij.problems

import com.intellij.openapi.editor.impl.DocumentImpl
import com.intellij.testFramework.junit5.TestApplication
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@TestApplication
class ProblemRangesTest {

    private val document = DocumentImpl("class A {\n    \tgiven(x);   \n\n}\n")

    @Test
    fun `spans the line from its first non-blank character to its last`() {
        assertEquals("given(x);", ProblemRanges.lineRange(document, 2, null)?.substring(document.text))
    }

    @Test
    fun `starts at the column when there is one`() {
        assertEquals("(x);", ProblemRanges.lineRange(document, 2, 10)?.substring(document.text))
    }

    @Test
    fun `no range for an unknown, blank or out-of-range line`() {
        assertEquals(listOf(null, null, null, null), listOf(null, -1, 3, 99).map { ProblemRanges.lineRange(document, it, null) })
    }
}
