# R8 rules for JBOS. The libraries (Compose, Room, Media3, OkHttp, Retrofit, kotlinx.serialization,
# Coil, WorkManager) ship their own rules; these cover JBOS's own code.

# Enum constants are stored by name: in the database (ContentType), in DataStore settings
# (LiveFormat, SortOrder, PictureMode, CategoryFormat, SubtitleSize...) and in navigation
# arguments. Renaming them would make saved values unreadable after an update.
-keepclassmembernames enum dev.jbos.** { <fields>; }

# Readable stack traces in JBOS's own logs and crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Type-safe navigation finds enum route arguments (PlayerKind, ...) with Class.forName on the
# class's own name, so our enums keep their class names too.
-keepnames enum dev.jbos.**
