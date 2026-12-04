package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Reviewed starter catalogue of modern, openly licensed Blender Open Movies.
 * These are real direct MP4 candidates, not metadata-only title records.
 * Each entry retains its attribution and source/license evidence.
 */
public final class BlenderOpenMovieCatalog {
    public static final class Entry {
        public final String id;
        public final String title;
        public final String playbackUrl;
        public final String license;
        public final String sourcePage;
        public final String licenseEvidence;
        public final int year;

        Entry(String id, String title, String playbackUrl, String license,
              String sourcePage, String licenseEvidence, int year) {
            this.id = id;
            this.title = title;
            this.playbackUrl = playbackUrl;
            this.license = license;
            this.sourcePage = sourcePage;
            this.licenseEvidence = licenseEvidence;
            this.year = year;
        }
    }

    private static final String VIDEO = "https://video.blender.org/object-storage/web_videos/";
    private static final String PAGE = "https://video.blender.org/w/";

    private static final List<Entry> ENTRIES;
    static {
        ArrayList<Entry> entries = new ArrayList<>();
        entries.add(new Entry("singularity", "Singularity",
                VIDEO + "f91fd74e-a81f-48ec-b92b-c9504ac46e31-1080.mp4",
                "CC BY 4.0", PAGE + "4pSeQCu9XXz9wWMh5gTNMf",
                "https://studio.blender.org/projects/singularity/", 2026));
        entries.add(new Entry("spring", "Spring",
                VIDEO + "3d95fb3d-c866-42c8-9db1-fe82f48ccb95-804.mp4",
                "CC BY 4.0", PAGE + "8B5QmoLSS3mWJ4fmZZu3Ye",
                "https://studio.blender.org/projects/spring/pages/about/", 2019));
        entries.add(new Entry("big-buck-bunny", "Big Buck Bunny",
                VIDEO + "6402b77c-b61f-4a06-96ca-c8420a2becf4-1080.mp4",
                "CC BY 3.0", PAGE + "dmhvQNzwBnrWy1iYzVv5g7",
                "https://peach.blender.org/about/", 2008));
        entries.add(new Entry("cosmos-laundromat", "Cosmos Laundromat",
                VIDEO + "f507dfdc-e73e-45a4-9778-d758cbe1ce96-804.mp4",
                "CC BY 3.0", PAGE + "wfW3bDTkUhQKRnEfT9Wpeq",
                "https://gooseberry.blender.org/about/", 2015));
        entries.add(new Entry("hero", "HERO",
                VIDEO + "6c79205c-bd3a-42b5-a8a2-ce7a2a166154-536.mp4",
                "CC BY 4.0", PAGE + "8KerEHuf8qyGtCVoAoEdzQ",
                "https://studio.blender.org/projects/api/assets/1146/?site_context=featured_artwork", 2018));
        entries.add(new Entry("glass-half", "Glass Half",
                VIDEO + "64222c8a-c4c7-4b3b-9850-7fb2078edcf6-1080.mp4",
                "CC BY 4.0", PAGE + "dnayqfMS4PAE9pSZ3kyVUb",
                "https://studio.blender.org/projects/api/assets/141/?site_context=featured_artwork", 2015));
        entries.add(new Entry("llamigos", "Caminandes: Llamigos",
                VIDEO + "23f3ef79-15dc-44c5-aa45-cf92e78a4509-1080.mp4",
                "CC BY 4.0", PAGE + "5ruRYckTcQMTMQvyqMnVsr",
                "https://studio.blender.org/projects/api/assets/2417/?site_context=featured_artwork", 2016));
        entries.add(new Entry("daily-dweebs", "The Daily Dweebs",
                VIDEO + "7b2eff2a-35f2-4403-9d88-d0dd6e4b5ba1-1080.mp4",
                "CC BY 4.0", PAGE + "gdfAeNysimipmpo7AbgaTp",
                "https://studio.blender.org/projects/api/assets/1053/?site_context=gallery", 2017));
        ENTRIES = Collections.unmodifiableList(entries);
    }

    private BlenderOpenMovieCatalog() {}

    public static List<Entry> entries() {
        return ENTRIES;
    }

    public static boolean isReviewedDirectSource(Entry entry) {
        return entry != null && entry.id != null && !entry.id.isEmpty()
                && entry.playbackUrl != null && entry.playbackUrl.startsWith(VIDEO)
                && entry.playbackUrl.endsWith(".mp4")
                && entry.license != null && entry.license.startsWith("CC BY ")
                && entry.sourcePage != null && entry.sourcePage.startsWith(PAGE)
                && entry.licenseEvidence != null && entry.licenseEvidence.startsWith("https://");
    }
}
