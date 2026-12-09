package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ColumnInfo;
import androidx.room.Index;
import androidx.room.Ignore;

/** One validated XMLTV programme owned by a feed and canonical Room channel. */
@Entity(tableName="epg_programmes",
        primaryKeys={"feedId","channelId","startMillis"},
        indices={@Index(value={"channelId","startMillis","endMillis"}),
                @Index(value={"feedId","startMillis"})})
public class EpgProgrammeEntity {
    @NonNull public String feedId;
    @NonNull public String channelId;
    @NonNull public String providerChannelId;
    @NonNull @ColumnInfo(defaultValue = "''") public String catchupId;
    public long startMillis;
    public long endMillis;
    @NonNull public String title;
    @NonNull public String description;
    public long fetchedAt;

    @Ignore
    public EpgProgrammeEntity(@NonNull String feedId,@NonNull String channelId,
            @NonNull String providerChannelId,long startMillis,long endMillis,
            @NonNull String title,@NonNull String description,long fetchedAt) {
        this(feedId,channelId,providerChannelId,"",startMillis,endMillis,title,description,fetchedAt);
    }

    public EpgProgrammeEntity(@NonNull String feedId,@NonNull String channelId,
            @NonNull String providerChannelId,@NonNull String catchupId,
            long startMillis,long endMillis,@NonNull String title,
            @NonNull String description,long fetchedAt) {
        this.feedId=feedId;this.channelId=channelId;this.providerChannelId=providerChannelId;
        this.catchupId=catchupId==null?"":catchupId;
        this.startMillis=startMillis;this.endMillis=endMillis;this.title=title;
        this.description=description;this.fetchedAt=fetchedAt;
    }
}
