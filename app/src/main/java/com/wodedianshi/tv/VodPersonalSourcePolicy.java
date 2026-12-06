package com.wodedianshi.tv;

import java.net.URI;
import java.util.Locale;

/**
 * Separates a user's private playback source from the copyright status of the
 * underlying work. "Personal use" labels are not treated as a licence.
 *
 * This policy only classifies and validates a source for private catalogue
 * storage. It does not fetch, mirror, redistribute or authorize media.
 */
public final class VodPersonalSourcePolicy {
    public enum SourceKind {
        USER_OWNED_FILE,
        USER_SUPPLIED_PRIVATE_URL,
        LICENSED_SERVICE_URL,
        OPEN_CATALOGUE_URL
    }

    public enum RightsEvidence {
        USER_OWNS_COPY_OR_CREATED_FILE,
        USER_ASSERTS_AUTHORIZED_ACCESS,
        LICENSE_DOCUMENTED,
        OPEN_LICENSE_DOCUMENTED,
        PUBLIC_DOMAIN_VERIFIED,
        RIGHTS_UNVERIFIED
    }

    public enum SharingPolicy {
        DEVICE_PRIVATE_ONLY,
        NEVER_EXPORT_MEDIA_URL
    }

    public static final class Decision {
        public final boolean accepted;
        public final String normalizedUri;
        public final SourceKind sourceKind;
        public final RightsEvidence rightsEvidence;
        public final SharingPolicy sharingPolicy;
        public final String reason;

        private Decision(boolean accepted, String normalizedUri, SourceKind sourceKind,
                         RightsEvidence rightsEvidence, String reason) {
            this.accepted = accepted;
            this.normalizedUri = normalizedUri;
            this.sourceKind = sourceKind;
            this.rightsEvidence = rightsEvidence;
            this.sharingPolicy = SharingPolicy.DEVICE_PRIVATE_ONLY;
            this.reason = reason;
        }
    }

    private VodPersonalSourcePolicy() { }

    /**
     * Classifies a user-entered source. A source may be saved privately even
     * when rights evidence is unverified, but that state remains explicit.
     */
    public static Decision classify(String rawUri, SourceKind kind,
                                    RightsEvidence evidence) {
        if (kind == null || evidence == null) {
            return rejected("Source kind and rights evidence are required");
        }
        String value = rawUri == null ? "" : rawUri.trim();
        if (value.isEmpty()) return rejected("Source address is empty");

        final URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException invalid) {
            return rejected("Source address is not a valid URI");
        }

        String scheme = uri.getScheme();
        if (scheme == null) return rejected("Source address must declare a supported scheme");
        String normalizedScheme = scheme.toLowerCase(Locale.ROOT);
        boolean supported = "https".equals(normalizedScheme)
                || "http".equals(normalizedScheme)
                || "content".equals(normalizedScheme)
                || "file".equals(normalizedScheme)
                || "smb".equals(normalizedScheme);
        if (!supported) return rejected("Unsupported source scheme");

        if (("http".equals(normalizedScheme) || "https".equals(normalizedScheme))
                && (uri.getHost() == null || uri.getHost().trim().isEmpty())) {
            return rejected("Network source must include a host");
        }
        if (("content".equals(normalizedScheme) || "file".equals(normalizedScheme))
                && uri.getSchemeSpecificPart().trim().isEmpty()) {
            return rejected("Local source path is empty");
        }

        if (kind == SourceKind.USER_OWNED_FILE
                && !("content".equals(normalizedScheme) || "file".equals(normalizedScheme))) {
            return rejected("User-owned file must use a local file or content URI");
        }
        if (kind != SourceKind.USER_OWNED_FILE
                && ("content".equals(normalizedScheme) || "file".equals(normalizedScheme))) {
            return rejected("Local file URI must be classified as a user-owned file");
        }

        return new Decision(true, uri.toASCIIString(), kind, evidence,
                evidence == RightsEvidence.RIGHTS_UNVERIFIED
                        || evidence == RightsEvidence.USER_ASSERTS_AUTHORIZED_ACCESS
                        ? "Saved privately; rights evidence is not independently verified"
                        : "Saved privately with the supplied rights evidence");
    }

    /** "Personal use only" is descriptive metadata, never proof of permission. */
    public static RightsEvidence evidenceFromLabel(String label) {
        String text = label == null ? "" : label.toLowerCase(Locale.ROOT);
        if (text.contains("personal use") || text.contains("自用")
                || text.contains("不传播") || text.contains("no redistribution")) {
            return RightsEvidence.RIGHTS_UNVERIFIED;
        }
        return RightsEvidence.RIGHTS_UNVERIFIED;
    }

    private static Decision rejected(String reason) {
        return new Decision(false, "", null, RightsEvidence.RIGHTS_UNVERIFIED, reason);
    }
}
