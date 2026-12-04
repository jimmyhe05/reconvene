package com.reconvene.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

// Version 2 added host uid and members, version 3 groups and their chat, version 5 the study timer. Room is only a cache of
// Firestore, so AppContainer rebuilds it on a version change instead of migrating; everything
// comes back on the next refresh or sync.
@Database(entities = [PodEntity::class, GroupEntity::class, MessageEntity::class], version = 5)
@TypeConverters(Converters::class)
abstract class ReconveneDatabase : RoomDatabase() {
    abstract fun podDao(): PodDao

    abstract fun groupDao(): GroupDao

    abstract fun messageDao(): MessageDao
}
