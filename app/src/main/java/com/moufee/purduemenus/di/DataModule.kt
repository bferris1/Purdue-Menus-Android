package com.moufee.purduemenus.di

import com.moufee.purduemenus.repository.FavoritesDataSource
import com.moufee.purduemenus.repository.LocalFavoritesDataSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {
    @Binds
    abstract fun provideLocalDataSource(localFavoritesDataSource: LocalFavoritesDataSource): FavoritesDataSource
}
