package app.resonance.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUpdateCheckerTest {
    @Test
    fun comparesReleaseVersionsNumerically() {
        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.10.0", "1.9.9"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("1.2.0", "1.1.9"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("v1.1.0", "1.1.0"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("1.0.9", "1.1.0"))
    }

    @Test
    fun acceptsOnlyTheOfficialHttpsReleasePage() {
        assertTrue(
            GitHubUpdateChecker.isOfficialReleasePage(
                "https://github.com/knucklegroup/resonance-android/releases/tag/v1.2.0"
            )
        )
        assertFalse(
            GitHubUpdateChecker.isOfficialReleasePage(
                "https://github.com.attacker.example/knucklegroup/resonance-android/releases/tag/v1.2.0"
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonNumericReleaseTags() {
        GitHubUpdateChecker.isNewerVersion("v1.2.0-beta", "1.1.0")
    }
}
