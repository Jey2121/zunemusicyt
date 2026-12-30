package com.example.di

import com.example.data.remote.metadata.MetadataProvider
import com.example.data.remote.metadata.YouTubeMusicMetadataProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class MetadataModule {

    @Binds
    @Singleton
    abstract fun bindMetadataProvider(
        impl: YouTubeMusicMetadataProvider
    ): MetadataProvider
}
