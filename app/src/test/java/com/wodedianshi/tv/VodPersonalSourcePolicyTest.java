package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodPersonalSourcePolicyTest {
    @Test public void personalUseLabelDoesNotBecomePermission() {
        assertEquals(VodPersonalSourcePolicy.RightsEvidence.RIGHTS_UNVERIFIED,
                VodPersonalSourcePolicy.evidenceFromLabel("仅供个人自用，不得传播"));
    }

    @Test public void acceptsPrivateUserSuppliedHttpsUrlWithoutClaimingItIsLicensed() {
        VodPersonalSourcePolicy.Decision result = VodPersonalSourcePolicy.classify(
                "https://media.example.test/movie.m3u8",
                VodPersonalSourcePolicy.SourceKind.USER_SUPPLIED_PRIVATE_URL,
                VodPersonalSourcePolicy.RightsEvidence.RIGHTS_UNVERIFIED);
        assertTrue(result.accepted);
        assertEquals(VodPersonalSourcePolicy.SharingPolicy.DEVICE_PRIVATE_ONLY,
                result.sharingPolicy);
        assertEquals(VodPersonalSourcePolicy.RightsEvidence.RIGHTS_UNVERIFIED,
                result.rightsEvidence);
    }

    @Test public void acceptsUserOwnedLocalContentUri() {
        VodPersonalSourcePolicy.Decision result = VodPersonalSourcePolicy.classify(
                "content://media/external/video/media/42",
                VodPersonalSourcePolicy.SourceKind.USER_OWNED_FILE,
                VodPersonalSourcePolicy.RightsEvidence.USER_OWNS_COPY_OR_CREATED_FILE);
        assertTrue(result.accepted);
    }

    @Test public void rejectsExecutableAndUnknownSchemes() {
        assertFalse(VodPersonalSourcePolicy.classify(
                "javascript:alert(1)",
                VodPersonalSourcePolicy.SourceKind.USER_SUPPLIED_PRIVATE_URL,
                VodPersonalSourcePolicy.RightsEvidence.RIGHTS_UNVERIFIED).accepted);
    }

    @Test public void rejectsNetworkSourceWithoutHost() {
        assertFalse(VodPersonalSourcePolicy.classify(
                "https:///movie.mp4",
                VodPersonalSourcePolicy.SourceKind.USER_SUPPLIED_PRIVATE_URL,
                VodPersonalSourcePolicy.RightsEvidence.RIGHTS_UNVERIFIED).accepted);
    }

    @Test public void localFileCannotBeMislabelledAsRemoteUrl() {
        assertFalse(VodPersonalSourcePolicy.classify(
                "file:///sdcard/Movies/film.mp4",
                VodPersonalSourcePolicy.SourceKind.USER_SUPPLIED_PRIVATE_URL,
                VodPersonalSourcePolicy.RightsEvidence.RIGHTS_UNVERIFIED).accepted);
    }
}
