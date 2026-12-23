package app.grams.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
    entities = [LocalMediaEntity::class, CloudItemEntity::class, UploadPartEntity::class, LogEntity::class,
        PhotoFolder::class, FolderItem::class],
    version = 2,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class GramsDatabase : RoomDatabase() {
    abstract fun local(): LocalMediaDao
    abstract fun cloud(): CloudDao
    abstract fun parts(): UploadPartDao
    abstract fun folders(): FolderDao
    abstract fun log(): LogDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE photo_folders (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, locked INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX index_photo_folders_name ON photo_folders(name)")
                db.execSQL("CREATE TABLE folder_items (rowKey TEXT NOT NULL PRIMARY KEY, folderId INTEGER NOT NULL, FOREIGN KEY(folderId) REFERENCES photo_folders(id) ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX index_folder_items_folderId ON folder_items(folderId)")
            }
        }

        fun build(context: Context): GramsDatabase =
            Room.databaseBuilder(context, GramsDatabase::class.java, "grams.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
