package org.wordpress.android

import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds

/**
 * Runs from [WordPressDebug.onCreate]. Lets optional debug tooling (e.g. Lustro, see src/lustro) start itself
 * without [WordPressDebug] referencing it, so the tooling can be left out of the build entirely.
 */
fun interface DebugAppStartHook {
    fun onAppCreate()
}

@InstallIn(SingletonComponent::class)
@Module
interface DebugAppStartHooksModule {
    @Multibinds
    fun debugAppStartHooks(): Set<DebugAppStartHook>
}
