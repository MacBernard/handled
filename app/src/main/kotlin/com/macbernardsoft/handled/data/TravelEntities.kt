package com.macbernardsoft.handled.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Prompt G2: Structured travel itinerary stored in SQLCipher.
 */
@Entity(
    tableName = "travel_itineraries",
    indices = [
        Index(value = ["linked_activity_id"]),
        Index(value = ["departure_millis"]),
    ],
)
data class TravelItineraryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "linked_activity_id") val linkedActivityId: Long? = null,
    @ColumnInfo(name = "trip_title") val tripTitle: String,
    @ColumnInfo(name = "origin") val origin: String,
    @ColumnInfo(name = "destination") val destination: String,
    @ColumnInfo(name = "departure_millis") val departureMillis: Long,
    @ColumnInfo(name = "return_millis") val returnMillis: Long? = null,
    @ColumnInfo(name = "is_flight") val isFlight: Boolean = true,
    @ColumnInfo(name = "holds_scheduled") val holdsScheduled: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = createdAt,
)

@Entity(
    tableName = "travel_legs",
    indices = [
        Index(value = ["itinerary_id"]),
        Index(value = ["depart_millis"]),
    ],
)
data class TravelLegEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "itinerary_id") val itineraryId: Long,
    @ColumnInfo(name = "leg_index") val legIndex: Int,
    @ColumnInfo(name = "label") val label: String,
    @ColumnInfo(name = "origin") val origin: String,
    @ColumnInfo(name = "destination") val destination: String,
    @ColumnInfo(name = "depart_millis") val departMillis: Long,
    @ColumnInfo(name = "estimated_drive_minutes") val estimatedDriveMinutes: Int,
    @ColumnInfo(name = "arrival_buffer_minutes") val arrivalBufferMinutes: Int,
    @ColumnInfo(name = "hold_trigger_millis") val holdTriggerMillis: Long,
    @ColumnInfo(name = "hold_scheduled") val holdScheduled: Boolean = false,
)

@Entity(
    tableName = "travel_checklist_items",
    indices = [
        Index(value = ["itinerary_id"]),
    ],
)
data class TravelChecklistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "itinerary_id") val itineraryId: Long,
    @ColumnInfo(name = "category") val category: String,
    @ColumnInfo(name = "label") val label: String,
    @ColumnInfo(name = "checked") val checked: Boolean = false,
)

@Dao
interface TravelDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItinerary(itinerary: TravelItineraryEntity): Long

    @Query("SELECT * FROM travel_itineraries ORDER BY departure_millis ASC")
    fun observeItineraries(): Flow<List<TravelItineraryEntity>>

    @Query("SELECT * FROM travel_itineraries ORDER BY departure_millis ASC")
    suspend fun getAllItineraries(): List<TravelItineraryEntity>

    @Query("SELECT * FROM travel_itineraries WHERE linked_activity_id = :activityId LIMIT 1")
    suspend fun getByLinkedActivityId(activityId: Long): TravelItineraryEntity?

    @Query("SELECT * FROM travel_itineraries WHERE id = :id LIMIT 1")
    suspend fun getItineraryById(id: Long): TravelItineraryEntity?

    @Query("UPDATE travel_itineraries SET holds_scheduled = :scheduled, updated_at = :updatedAt WHERE id = :id")
    suspend fun setHoldsScheduled(id: Long, scheduled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE travel_itineraries SET departure_millis = :newDepartMillis, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateDeparture(id: Long, newDepartMillis: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM travel_itineraries WHERE id = :id")
    suspend fun deleteItinerary(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLegs(legs: List<TravelLegEntity>)

    @Query("SELECT * FROM travel_legs WHERE itinerary_id = :itineraryId ORDER BY leg_index ASC")
    fun observeLegs(itineraryId: Long): Flow<List<TravelLegEntity>>

    @Query("SELECT * FROM travel_legs WHERE itinerary_id = :itineraryId ORDER BY leg_index ASC")
    suspend fun getLegsForItinerary(itineraryId: Long): List<TravelLegEntity>

    @Query("SELECT * FROM travel_legs WHERE hold_scheduled = 1 AND hold_trigger_millis > :nowMillis ORDER BY hold_trigger_millis ASC")
    suspend fun getFutureScheduledHoldLegs(nowMillis: Long): List<TravelLegEntity>

    @Query("SELECT * FROM travel_legs WHERE id = :legId LIMIT 1")
    suspend fun getLegById(legId: Long): TravelLegEntity?

    @Query("UPDATE travel_legs SET hold_scheduled = :scheduled WHERE itinerary_id = :itineraryId")
    suspend fun setLegsHoldScheduled(itineraryId: Long, scheduled: Boolean)

    @Query("DELETE FROM travel_legs WHERE itinerary_id = :itineraryId")
    suspend fun deleteLegsForItinerary(itineraryId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChecklistItems(items: List<TravelChecklistItemEntity>)

    @Query("SELECT * FROM travel_checklist_items WHERE itinerary_id = :itineraryId ORDER BY category ASC, id ASC")
    fun observeChecklist(itineraryId: Long): Flow<List<TravelChecklistItemEntity>>

    @Query("SELECT * FROM travel_checklist_items WHERE itinerary_id = :itineraryId")
    suspend fun getChecklistForItinerary(itineraryId: Long): List<TravelChecklistItemEntity>

    @Query("UPDATE travel_checklist_items SET checked = :checked WHERE id = :itemId")
    suspend fun setChecklistChecked(itemId: Long, checked: Boolean)

    @Query("DELETE FROM travel_checklist_items WHERE itinerary_id = :itineraryId")
    suspend fun deleteChecklistForItinerary(itineraryId: Long)
}
