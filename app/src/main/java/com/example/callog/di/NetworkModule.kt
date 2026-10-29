package com.example.callog.di

import com.example.callog.core.config.SupabaseDefaults
import com.example.callog.domain.model.SupabaseConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideSupabaseConfig(): SupabaseConfig {
        return SupabaseConfig(
            url = SupabaseDefaults.URL,
            apiKey = SupabaseDefaults.ANON_KEY
        )
    }
}

