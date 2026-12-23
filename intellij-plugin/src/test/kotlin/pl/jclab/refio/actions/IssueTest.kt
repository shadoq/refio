package pl.jclab.refio.actions

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class IssueTest {
    @Test fun boundedPreviewDoesNotIncludeCredentials() {
        val draft = Issue.draft("Foo.kt:5", "password=private123\n" + "x".repeat(9000), true)
        assertFalse(draft.contains("private123"))
        assertTrue(draft.contains("Foo.kt:5"))
        assertTrue(draft.length < 4300)
    }
}
