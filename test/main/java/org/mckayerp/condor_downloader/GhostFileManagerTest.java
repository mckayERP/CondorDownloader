package org.mckayerp.condor_downloader;


import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class GhostFileManagerTest
{

    @Test
    final void givenAZipFileName_ReturnsGhostFileName()
    {
        String zipFileName = "263690.zip";
        String taskCode = "EQUHAC";
        String ghostID = "263690";
        String contestNumber = "T3X";
        String newName = GhostFileManager.findNewFileName(taskCode, ghostID, contestNumber);
        assertEquals("Ghost_EQUHAC_T3X_263690.ftr", newName);
    }
}