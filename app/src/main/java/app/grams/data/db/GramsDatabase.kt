package app.grams.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

class Converters {
    private val json = Json { ignoreUnknownKeys = true }
    private val partsSerializer = ListSerializer(CloudPart.serializer())

    @TypeConverter
    fun partsToString(parts: List<CloudPart>): String = json.encodeToString(partsSerializer, parts)

    @TypeConverter
    fun stringToParts(value: String): List<CloudPart> =
        if (value.isBlank()) emptyList() else json.decodeFromString(partsSerializer, value)
}

@Database(
    entities = [LocalMediaEntity::class, CloudItemEntity::class, UploadPartEntity::class, LogEntity::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class GramsDatabase : RoomDatabase() {
    abstract fun local(): LocalMediaDao
    abstract fun cloud(): CloudDao
    abstract fun parts(): UploadPartDao
    abstract fun log(): LogDao

    companion object {
        fun build(context: Context): GramsDatabase =
            Room.databaseBuilder(context, GramsDatabase::class.java, "grams.db")
                // Everything in here can be rebuilt from MediaStore and the library index.
                .fallbackToDestructiveMigration(true)
                .build()
    }
}
