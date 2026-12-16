package com.polar.pulsecoach.di

import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.body.BodyRepository
import com.polar.pulsecoach.coach.CoachAgent
import com.polar.pulsecoach.goals.GoalRepository
import com.polar.pulsecoach.heart.HeartSummarySource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CoachModule {

    @Provides
    @Singleton
    fun provideCoachAgent(auth: AuthRepository, body: BodyRepository, goals: GoalRepository, heart: HeartSummarySource): CoachAgent =
        CoachAgent(auth, body, goals, heart.summary)
}
