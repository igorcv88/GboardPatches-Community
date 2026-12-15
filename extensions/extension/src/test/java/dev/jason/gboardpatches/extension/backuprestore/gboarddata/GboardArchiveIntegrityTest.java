package dev.jason.gboardpatches.extension.backuprestore.gboarddata;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import org.junit.Test;
import static org.junit.Assert.*;

public class GboardArchiveIntegrityTest {
    @Test public void verifiesActualExpandedBytesBeforeRestore() throws IOException {
        byte[] bytes = {1, 2, 3, 4};
        CRC32 checksum = new CRC32();
        checksum.update(bytes);
        ZipEntry entry = new ZipEntry("providers/test/item");
        entry.setSize(bytes.length);
        entry.setCrc(checksum.getValue());
        assertEquals(4, verify(bytes, entry, 4));
        assertThrows(IOException.class, () -> verify(bytes, entry, 3));
        bytes[1] ^= 1;
        assertThrows(IOException.class, () -> verify(bytes, entry, 4));
    }

    private long verify(byte[] bytes, ZipEntry entry, long budget) throws IOException {
        return GboardDataBackupArchive.verifyEntry(new ByteArrayInputStream(bytes), entry,
                budget, new byte[2]);
    }
}
