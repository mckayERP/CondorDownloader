package org.mckayerp.condor_downloader;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

public class DownloadManagerTest
{

    DownloadData data = new CondorDownloadData()
            .withNumberToDownload(Integer.parseInt("5")).withTaskCode("ABCDE")
            .withFirefoxExecutablePath("C:\\Program Files\\Mozilla Firefox\\firefox.exe")
            .withStatusProvider(new Controller());
    DownloadManager manager = new DownloadManager(data);

    @Test
    public final void whenGivenANullDriver_getCondorVersionThrowsException()
    {

        assertThrows(IllegalArgumentException.class, () ->
        {
            manager.getCondorVersion(null);
        });

    }

    @Test
    public final void getWebDriver_returnsDriver() {

        GeckoDriverManager.setup();
        assertNotNull(manager.getWebDriver());

    }

}
