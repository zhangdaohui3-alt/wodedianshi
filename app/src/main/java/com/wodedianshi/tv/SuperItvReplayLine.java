package com.wodedianshi.tv;

/**
 * Data contract reconstructed from the Super iTV replay_list_table schema.
 *
 * This is intentionally a transport/storage model only: undocumented meanings
 * of isp, bt, psize, vfmt, afmt, timeshift and work are preserved verbatim
 * rather than guessed. A line is not playable until a permitted resolver has
 * produced a media endpoint and the existing playback health gate accepts it.
 */
public final class SuperItvReplayLine {
    public final String ename;
    public final String src;
    public final String isp;
    public final int bt;
    public final String psize;
    public final String vfmt;
    public final String afmt;
    public final String timeshift;
    public final int score;
    public final String work;

    public SuperItvReplayLine(String ename, String src, String isp, int bt,
            String psize, String vfmt, String afmt, String timeshift,
            int score, String work) {
        this.ename = clean(ename);
        this.src = clean(src);
        this.isp = clean(isp);
        this.bt = bt;
        this.psize = clean(psize);
        this.vfmt = clean(vfmt);
        this.afmt = clean(afmt);
        this.timeshift = clean(timeshift);
        this.score = score;
        this.work = clean(work);
    }

    /** Required identity and source fields from the observed table schema. */
    public boolean hasMinimumIdentity() {
        return !ename.isEmpty() && !src.isEmpty();
    }

    /** Exact equality is used for deduplication; URL rewriting is not safe here. */
    public boolean sameStoredLine(SuperItvReplayLine other) {
        return other != null
                && ename.equals(other.ename)
                && src.equals(other.src)
                && isp.equals(other.isp)
                && bt == other.bt
                && psize.equals(other.psize)
                && vfmt.equals(other.vfmt)
                && afmt.equals(other.afmt)
                && timeshift.equals(other.timeshift)
                && score == other.score
                && work.equals(other.work);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
