package org.wordpress.android.ui.accounts.applicationpassword

import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test

private const val SITE_ID = 3
private const val OTHER_SITE_ID = 4

class ApplicationPasswordCreatedNotifierTest {
    private lateinit var notifier: ApplicationPasswordCreatedNotifier

    @Before
    fun setUp() {
        notifier = ApplicationPasswordCreatedNotifier()
    }

    @Test
    fun `a created password is pending until it is consumed`() {
        notifier.notifyPasswordCreated(SITE_ID)

        assertThat(notifier.pendingSiteIds.value).containsExactly(SITE_ID)
        assertThat(notifier.consume(SITE_ID)).isTrue()
        assertThat(notifier.pendingSiteIds.value).isEmpty()
    }

    @Test
    fun `only the first consumer gets the notice`() {
        notifier.notifyPasswordCreated(SITE_ID)

        assertThat(notifier.consume(SITE_ID)).isTrue()
        assertThat(notifier.consume(SITE_ID)).isFalse()
    }

    @Test
    fun `consuming one site leaves the others pending`() {
        notifier.notifyPasswordCreated(SITE_ID)
        notifier.notifyPasswordCreated(OTHER_SITE_ID)

        assertThat(notifier.consume(SITE_ID)).isTrue()

        assertThat(notifier.pendingSiteIds.value).containsExactly(OTHER_SITE_ID)
    }

    @Test
    fun `a site reported twice before anything shows it is one notice`() {
        notifier.notifyPasswordCreated(SITE_ID)
        notifier.notifyPasswordCreated(SITE_ID)

        assertThat(notifier.consume(SITE_ID)).isTrue()
        assertThat(notifier.consume(SITE_ID)).isFalse()
    }

    @Test
    fun `a site nobody reported has nothing to consume`() {
        assertThat(notifier.consume(SITE_ID)).isFalse()
    }

    @Test
    fun `clear drops every pending notice`() {
        notifier.notifyPasswordCreated(SITE_ID)
        notifier.notifyPasswordCreated(OTHER_SITE_ID)

        notifier.clear()

        assertThat(notifier.pendingSiteIds.value).isEmpty()
    }
}
