package com.astraedus.nudge.di

import android.content.Context
import androidx.room.Room
import com.astraedus.nudge.data.db.NudgeDatabase
import com.astraedus.nudge.data.db.dao.AppGroupDao
import com.astraedus.nudge.data.db.dao.BlockRuleDao
import com.astraedus.nudge.data.db.dao.DailyAppUsageDao
import com.astraedus.nudge.data.db.dao.SurfaceUsageDao
import com.astraedus.nudge.data.db.dao.TrustSessionDao
import com.astraedus.nudge.data.db.dao.UsageEventDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): NudgeDatabase {
        return Room.databaseBuilder(
            context,
            NudgeDatabase::class.java,
            "nudge.db"
        ).addMigrations(
            NudgeDatabase.MIGRATION_1_2,
            NudgeDatabase.MIGRATION_2_3,
            NudgeDatabase.MIGRATION_3_4,
            NudgeDatabase.MIGRATION_4_5,
            NudgeDatabase.MIGRATION_5_6,
            NudgeDatabase.MIGRATION_6_7,
            NudgeDatabase.MIGRATION_7_8,
            NudgeDatabase.MIGRATION_8_9,
            NudgeDatabase.MIGRATION_9_10,
            NudgeDatabase.MIGRATION_10_11,
            NudgeDatabase.MIGRATION_11_12,
            NudgeDatabase.MIGRATION_12_13,
            NudgeDatabase.MIGRATION_13_14,
            NudgeDatabase.MIGRATION_14_15,
            NudgeDatabase.MIGRATION_15_16,
            NudgeDatabase.MIGRATION_16_17,
            NudgeDatabase.MIGRATION_17_18,
            NudgeDatabase.MIGRATION_18_19,
            NudgeDatabase.MIGRATION_19_20
        ).build()
    }

    @Provides
    fun provideBlockRuleDao(db: NudgeDatabase): BlockRuleDao = db.blockRuleDao()

    @Provides
    fun provideAppGroupDao(db: NudgeDatabase): AppGroupDao = db.appGroupDao()

    @Provides
    fun provideUsageEventDao(db: NudgeDatabase): UsageEventDao = db.usageEventDao()

    @Provides
    fun provideSurfaceUsageDao(db: NudgeDatabase): SurfaceUsageDao = db.surfaceUsageDao()

    @Provides
    fun provideDailyAppUsageDao(db: NudgeDatabase): DailyAppUsageDao = db.dailyAppUsageDao()

    @Provides
    fun provideTrustSessionDao(db: NudgeDatabase): TrustSessionDao = db.trustSessionDao()
}
