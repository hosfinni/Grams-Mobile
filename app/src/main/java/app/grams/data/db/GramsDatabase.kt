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
    @TypeConverter
    fun partsToString(parts: List<CloudPart>): String = PartsCodec.encode(parts)

    @TypeConverter
    fun stringToParts(value: String): List<CloudPart> = PartsCodec.decode(value)
}

/** Kept out of [Converters] so Room's annotation processor never has to resolve serializer types. */
internal object PartsCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(parts: List<CloudPart>): String = json.encodeToString(ListSerializer(CloudPart.serializer()), parts)

    fun decode(value: String): List<CloudPart> =
        if (value.isBlank()) emptyList() else json.decodeFromString(ListSerializer(CloudPart.serializer()), value)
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
