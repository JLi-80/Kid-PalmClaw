package com.palmclaw.storage.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.palmclaw.storage.entities.ChildProfileEntity
import com.palmclaw.storage.entities.CompanionProfileStateEntity
import com.palmclaw.storage.entities.CompanionProfileVersionEntity
import com.palmclaw.storage.entities.CompanionStyleEntity
import com.palmclaw.storage.entities.ParentObservationNotesEntity

@Dao
interface CompanionDao {
    @Query("SELECT * FROM child_profiles WHERE memberId = :memberId LIMIT 1")
    suspend fun getChildProfile(memberId: String): ChildProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putChildProfile(profile: ChildProfileEntity)

    @Query("SELECT * FROM companion_styles WHERE memberId = :memberId LIMIT 1")
    suspend fun getStyle(memberId: String): CompanionStyleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putStyle(style: CompanionStyleEntity)

    @Query("SELECT * FROM parent_observation_notes WHERE memberId = :memberId LIMIT 1")
    suspend fun getNotes(memberId: String): ParentObservationNotesEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putNotes(notes: ParentObservationNotesEntity)

    @Query("SELECT COALESCE(MAX(versionNumber), 0) FROM companion_profile_versions WHERE memberId = :memberId")
    suspend fun maxVersionNumber(memberId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putVersion(version: CompanionProfileVersionEntity)

    @Query("SELECT * FROM companion_profile_versions WHERE id = :id LIMIT 1")
    suspend fun getVersion(id: String): CompanionProfileVersionEntity?

    @Query("SELECT * FROM companion_profile_versions WHERE memberId = :memberId ORDER BY versionNumber DESC")
    suspend fun listVersions(memberId: String): List<CompanionProfileVersionEntity>

    @Query("UPDATE companion_profile_versions SET status = :status WHERE id = :id")
    suspend fun setVersionStatus(id: String, status: String)

    @Query("SELECT * FROM companion_profile_state WHERE memberId = :memberId LIMIT 1")
    suspend fun getState(memberId: String): CompanionProfileStateEntity?

    @Query("SELECT v.* FROM companion_profile_versions v INNER JOIN companion_profile_state s ON s.activeVersionId = v.id WHERE s.memberId = :memberId LIMIT 1")
    suspend fun getActiveVersion(memberId: String): CompanionProfileVersionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putState(state: CompanionProfileStateEntity)
}