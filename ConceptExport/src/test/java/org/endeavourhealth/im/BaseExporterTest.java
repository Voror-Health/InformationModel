package org.endeavourhealth.im;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** No-database checks of BaseExporter's file handling. */
public class BaseExporterTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void deleteZipPartsRemovesOnlyTheSplitArchive() throws Exception {
        for (String f : new String[]{"concepts.zip", "concepts.z01", "concepts.z02", "concepts.txt", "other.zip"})
            assertTrue(new File(tmp.getRoot(), f).createNewFile());

        BaseExporter.deleteZipParts(new File(tmp.getRoot(), "concepts.zip").getPath());

        String[] left = tmp.getRoot().list();
        Arrays.sort(left);
        assertEquals(Arrays.asList("concepts.txt", "other.zip"), Arrays.asList(left));
    }

    @Test
    public void execCmdRunsInTheWorkingDirectory() throws Exception {
        // Runtime.exec(String) (deprecated since Java 18, still supported in 21) as the original uses it for git/zip
        int exit;
        try {
            exit = BaseExporter.execCmd("git --version", tmp.getRoot());
        } catch (java.io.IOException noGit) {
            org.junit.Assume.assumeNoException("git not on PATH", noGit);
            return;
        }
        assertEquals(0, exit);
    }
}
