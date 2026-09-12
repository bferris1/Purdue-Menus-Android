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

/**
 * The scope that owns work outliving whoever asked for it: shared menu loads, and order and
 * visibility writes that must not die with the screen that submitted them. A [SupervisorJob] keeps
 * one failed load from cancelling the rest.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

/**
 * Concurrency primitives come from the graph rather than being referenced directly, so tests can
 * substitute a test scope and dispatcher.
 */
@Module
@InstallIn(SingletonComponent::class)
internal class ConcurrencyModule {
    @Singleton
    @Provides
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO
}
