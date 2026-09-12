package com.moufee.purduemenus.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

/** Application-wide scope for shared loads and accepted writes that must outlive any caller. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

/**
 * Coroutine infrastructure, replacing the old Java [com.moufee.purduemenus.util.AppExecutors].
 * Provided here (rather than hard-coded in repositories) so tests can substitute a TestScope or
 * StandardTestDispatcher.
 */
@Module
@InstallIn(SingletonComponent::class)
internal object ConcurrencyModule {

    @Singleton
    @Provides
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO
}
