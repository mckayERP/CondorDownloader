package org.mckayerp.condor_downloader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

import static org.mckayerp.condor_downloader.CondorVersion.CONDOR_2;
import static org.mckayerp.condor_downloader.CondorVersion.CONDOR_3;

public class GhostFileManager
{

    static Logger logger = Logger.getLogger(GhostFileManager.class.getName());

    public static String findNewFileName(String taskCode, String ghostID, String contestNumber)
    {

        return "Ghost_" + taskCode + "_" + contestNumber + "_" + ghostID + ".ftr";

    }

    public static void extractGhostFilesFromZipFiles(List<GhostData> ghostDataList, Path downloadDirectory, Path newGhostDirectoryPath, String taskCode)
    {
        try (Stream<Path> files = Files.walk(downloadDirectory))
        {
            files.filter(zipPath -> zipPath.toFile().getName().endsWith(".zip")).forEach(zipPath ->
            {
                String zipFileName = zipPath.toFile().getName();
                String ghostID = zipFileName.substring(0,zipFileName.lastIndexOf(".zip"));
                String[] contestNumber = new String[1];
                ghostDataList.forEach(ghostData -> {
                    if (ghostData.fileID.equals(ghostID)) {
                        contestNumber[0] = ghostData.contestNumber;
                    }
                });
                String newFileName = findNewFileName(taskCode, ghostID, contestNumber[0]);
                ZipFileManager.extractSingleFileFromArchiveAndRename(zipPath, newGhostDirectoryPath, newFileName);
                logger.log(Level.FINE, "Extracted " + zipFileName + " to " + newFileName);
            });
        } catch (IOException ignored)
        {
        }
    }

    public static void deleteGhostFiles()
    {

        deleteGhostFiles(ApplicationFolderManager.getFlightTracksFolder(CONDOR_2));
        deleteGhostFiles(ApplicationFolderManager.getFlightTracksFolder(CONDOR_3));

    }

    public static void deleteGhostFiles(Path directoryPath)
    {
        try (Stream<Path> files = Files.walk(directoryPath))
        {
            files.filter(path -> path.getParent().equals(directoryPath) && path.toFile().getName().startsWith("Ghost_") && (path.toFile().getName().endsWith(".ftr") || path.toFile().getName().endsWith(".igc"))).forEach(path ->
            {
                if (!path.toFile().delete())
                    logger.log(Level.WARNING, "Couldn't delete file " + path);
            });
        } catch (IOException e)
        {
            logger.log(Level.WARNING, "Couldn't delete ghost .ftr and .igc files: " + e);
        }
    }

}
