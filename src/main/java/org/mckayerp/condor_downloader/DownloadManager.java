package org.mckayerp.condor_downloader;

import javafx.concurrent.Task;
import org.openqa.selenium.By;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.firefox.FirefoxDriver;
import org.openqa.selenium.firefox.FirefoxOptions;
import org.openqa.selenium.firefox.FirefoxProfile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static org.mckayerp.condor_downloader.CondorVersion.CONDOR_2;
import static org.mckayerp.condor_downloader.CondorVersion.CONDOR_3;
import static org.mckayerp.condor_downloader.GhostFileManager.extractGhostFilesFromZipFiles;
import static org.mckayerp.condor_downloader.GhostIDFinder.findGhostIDs;
import static org.mckayerp.condor_downloader.ZipFileManager.deleteZipFiles;

public class DownloadManager
{

    private final static Logger logger = Logger.getLogger(DownloadManager.class.getName());
    private final DownloadData downloadData;
    private Integer numberToDownload;
    private String taskCode;
    private Path firefoxPath;
    private Path downloadDirectory;
    private StatusProvider statusProvider;
    private CondorVersion condorVersion;
    private boolean condor2DirectoryExists;
    private boolean condor3DirectoryExists;
    private Path ghostFolderPath;
    private Path ghostTaskFolder;
    private boolean flightPlanSelected;
    private boolean isCopyGhostsToFlightTrackFolderSelected;
    private boolean isCopyGhostsFromCompetitionSelected;
    Task<Void> downloadTask = new Task<>()
    {
        @Override
        protected Void call()
        {
            download();
            return null;
        }
    };

    public DownloadManager(DownloadData data)
    {

        this.downloadData = data;
        setup();

    }

    public void startInBackground()
    {
        boolean trueSoDaemonThreadStopsIfApplicationQuits = true;
        Thread downloadThread = new Thread(downloadTask);
        downloadThread.setDaemon(trueSoDaemonThreadStopsIfApplicationQuits);
        downloadThread.start();
    }

    private void download()
    {

        GeckoDriverManager.setup();
        statusProvider.updateStatus("Starting download...", true, false);
        WebDriver driver = getWebDriver();
        boolean success = true;
        try
        {

            getTaskPageAndLogIn(driver);
            downloadFlightPlan(driver);
            downloadGhosts(getBestTimesForTask(driver));

        }
        catch (RuntimeException e) {
            success = false;
            statusProvider.updateStatus(e.getMessage());
        }

        if (success)
            statusProvider.updateStatus("Download complete.  Enjoy the flight!");

        driver.close();
        GeckoDriverManager.kill();

    }

    private void setup()
    {
        statusProvider = downloadData.getStatusProvider();
        numberToDownload = downloadData.getNumberToDownload();
        taskCode = downloadData.getTaskCode();
        firefoxPath = downloadData.getFirefoxExecutablePath();
        condor2DirectoryExists = downloadData.doesCondor2DirectoryExist();
        condor3DirectoryExists = downloadData.doesCondor3DirectoryExist();
        flightPlanSelected = downloadData.isDownloadFlightPlanSelected();
        isCopyGhostsToFlightTrackFolderSelected = downloadData.isCopyGhostsToFlightTrackFolderSelected();
        isCopyGhostsFromCompetitionSelected = downloadData.isCopyGhostsFromCompetitionSelected();

    }

    private void getTaskPageAndLogIn(WebDriver driver)
    {

        statusProvider.updateStatus("Opening condor.club...");
        String condorClubHomeURL = "https://condor.club";

        getPageTrappingException(driver, condorClubHomeURL);

        WebElement searchElement = driver.findElement(By.name("q"));
        searchElement.sendKeys(taskCode);
        wait(1000);
        WebElement searchButton = driver.findElement(By.xpath("//button[contains(.,'" + taskCode + "')]"));
        searchButton.click();

        statusProvider.updateStatus("Searching for the task on condor.club with code " + taskCode + "...");
        String pageSource = waitForPageToLoadAndCheckResultThrowingException(driver, "#" + taskCode, "\"0 tasks\"", "Task page");
        if (pageSource.contains("Task not available yet."))
        {
            throw new RuntimeException("The task was not found or is not available yet.  Please try again " +
                    "with a different task code.");
        }
        if (pageSource.contains("This task is currently used in competition and is not available now."))
        {
            throw new RuntimeException("The task is being used in a competition and is not available now.  " +
                    "Please try again with a different task code.");
        }

        condorVersion = getCondorVersion(driver);
        if (versionIsNotCompatible())
        {
            String warning = "The task selected is version * but it does not seem Condor * is " +
                    "installed. Please check the settings and try again or choose a task compatible with the " +
                    "installed version of Condor.";
            String versionNumber = condorVersion == CONDOR_2 ? "2" : "3";
            throw new RuntimeException(warning.replace("*", versionNumber));
        }

        logInFromTaskPage(driver);

        ghostFolderPath = ApplicationFolderManager.getGhostFolder(condorVersion);
        ghostTaskFolder = ApplicationFolderManager.getGhostTaskFolder(condorVersion, taskCode);

    }

    private String waitForPageToLoadAndCheckResultThrowingException(WebDriver driver, String goodPageString, String badPageString, String pageDescriptionOrName)
    {
        int maxWaitCount = 10;
        int count = 0;
        String pageSource = driver.getPageSource();
        boolean goodPage = pageSource != null && pageSource.contains(goodPageString);
        boolean badPage = pageSource != null && pageSource.contains(badPageString);
        boolean pageLoaded = goodPage || badPage;
        while (!pageLoaded && count++ < maxWaitCount)
        {
            wait(500);
            pageSource = driver.getPageSource();
            goodPage = pageSource != null && pageSource.contains(goodPageString);
            badPage = pageSource != null && pageSource.contains(badPageString);
            pageLoaded = goodPage || badPage;
        }

        if (goodPage)
        {
            statusProvider.updateStatus(pageDescriptionOrName + " found...");
        } else if (badPage)
        {
            throw new RuntimeException(pageDescriptionOrName + " was not found. Please check the information and try again.");
        } else
            throw new RuntimeException(pageDescriptionOrName + " was not found. There was a timeout. Please try again.");

        return pageSource;
    }

    private static void wait(int millis)
    {
        try
        {
            Thread.sleep(millis);
        } catch (InterruptedException ignored)
        {
        }
    }

    private static void getPageTrappingException(WebDriver driver, String url)
    {
        try
        {
            driver.get(url);
        }
        catch (TimeoutException e) {
            throw new RuntimeException("There was a timeout trying to load " + url + ". Please try again.");
        }
    }

    private void logInFromTaskPage(WebDriver driver)
    {
        statusProvider.updateStatus("Logging in...");
        WebElement myAccountButton = driver.findElement(By.xpath("//button[@aria-label='My account']"));
        myAccountButton.click();
        wait(500);
        WebElement popupSignInButton = driver.findElement(By.xpath("//button[contains(.,'Sign in')]"));
        popupSignInButton.click();
        wait(500);

        WebElement userEmailElement = driver.findElement(By.id("email"));
        WebElement passwordElement = driver.findElement(By.id("password"));
        userEmailElement.sendKeys(downloadData.getCondorClubUserEmail());
        passwordElement.sendKeys(downloadData.getCondorClubUserPassword());
        WebElement signInButton = driver.findElement(By.xpath("//button[contains(.,'Sign in')]"));
        signInButton.click();
        waitForLogin(driver);
    }

    private void waitForLogin(WebDriver driver)
    {

        int maxWaitCount = 10;
        int count = 0;
        String pageSource = driver.getPageSource();
        boolean loginSuccessful = pageSource != null && verifyLoggedIn(driver);
        boolean loginFailed = pageSource != null && pageSource.contains("Incorrect email or password.");
        boolean pageLoaded = loginSuccessful || loginFailed;
        while (!pageLoaded && count++ < maxWaitCount)
        {
            wait(1000);
            pageSource = driver.getPageSource();
            loginSuccessful = pageSource != null && verifyLoggedIn(driver);
            loginFailed = pageSource != null && pageSource.contains("Incorrect email or password.");
            pageLoaded = loginSuccessful || loginFailed;
        }

        if (loginSuccessful)
        {
            statusProvider.updateStatus("Login successful...");
        } else if (loginFailed)
        {
            throw new RuntimeException("Login was not successful. Please check the username and password in " +
                    "settings and try again.");
        } else
            throw new RuntimeException("Login was not successful. There was a timeout. Please try again.");

    }

    private boolean verifyLoggedIn(WebDriver driver) {

        // The My Account button will open a popup with Sign In or Logout depending on the status.  If the Logout
        // button is found, then we are logged in.
        try
        {
            WebElement myAccountButton = driver.findElement(By.xpath("//button[@aria-label='My account']"));
            myAccountButton.click();
            wait(500); // FOr the popup to open
        }
        catch (Exception e)
        {
            return false;
         }

        try
        {
            WebElement popupLogoutButton = driver.findElement(By.xpath("//button[contains(.,'Logout')]"));
        }
        catch (Exception e)
        {
            return false;
        }
        return true;

    }

    WebDriver getWebDriver()
    {
        downloadDirectory = ApplicationFolderManager.createOrClearTmpFolder();
        FirefoxProfile fxProfile = new FirefoxProfile();
        fxProfile.setPreference("browser.download.folderList", 2);
        fxProfile.setPreference("browser.download.manager.showWhenStarting", false);
        fxProfile.setPreference("browser.download.dir", downloadDirectory.toString());
        fxProfile.setPreference("browser.helperApps.neverAsk.saveToDisk", "zip");
        FirefoxOptions options = new FirefoxOptions();
        options.setProfile(fxProfile);
        options.setBinary(firefoxPath);
        options.addArguments("-headless");
        options.setPageLoadTimeout(Duration.ofSeconds(10));
        return new FirefoxDriver(options);
    }

    CondorVersion getCondorVersion(WebDriver driver)
    {
        if (driver == null)
        {
            logger.log(Level.SEVERE, "Web driver is null.");
            throw new IllegalArgumentException("WebDriver cannot be null! This is a bug.  Please report it.");
        }

        String pageSource = driver.getPageSource();
        if (pageSource == null)
        {
            String errorMsg = "Page source from the driver is null. This could be timeout.  Please try again. " +
                    "Without the page source, the app is unable to determine what the Condor version is.";
            statusProvider.updateStatus(Level.SEVERE, errorMsg);
            throw new RuntimeException(errorMsg);
        }

        statusProvider.updateStatus("Determining the Condor version...");
        String tagString = "Condor v";
        String subPage = pageSource.substring(pageSource.indexOf(tagString));
        Pattern pattern = Pattern.compile(tagString+"(\\d)");
        Matcher matcher = pattern.matcher(subPage);
        String version = "0";
        if (matcher.find())
            version = matcher.group(1);
        if (version.startsWith("2"))
        {
            statusProvider.updateStatus("  ... and it is Condor2.");
            condorVersion = CONDOR_2;
        } else if (version.startsWith("3"))
        {
            statusProvider.updateStatus("  ... and it is Condor3.");
            condorVersion = CONDOR_3;
        } else
        {
            statusProvider.updateStatus(Level.SEVERE, "Unable to tell what the Condor version is from the page " +
                    "data OR the version on the task page is incompatible with Condor2 or Condor3");
            throw new RuntimeException("Unable to tell from the page source what the Condor version is. " +
                    "This may be a bug. Please report it.");
        }

        return condorVersion;
    }

    private boolean versionIsNotCompatible()
    {
        return (condorVersion == CONDOR_2 && !condor2DirectoryExists
                || condorVersion == CONDOR_3 && !condor3DirectoryExists);
    }


    public void downloadFlightPlan(WebDriver driver)
    {

        if (!flightPlanSelected)
            return;

        statusProvider.updateStatus("Downloading the flight plan...");
        String taskPageURL = driver.getCurrentUrl();

        if (taskPageURL == null)
            throw new RuntimeException("Condor.club task page URL is null. This is a bug. Please report it.");

        String taskPageSource = driver.getPageSource();
        if (taskPageSource == null || taskPageSource.isEmpty())
            throw new RuntimeException("The task page source is null or empty! This may be a bug, but could also be a " +
                    "problem with the Internet. Please try again.  If the problem persists, please report it.");

        String taskID = getCondorClubTaskIDFromURL(driver);
        boolean downloadPossible = taskPageSource.contains("href=\"/download?id=" + taskID);
        if (!downloadPossible)
        {
            throw new RuntimeException("The flight plan can't be downloaded. It may be active in a competition " +
                    "or not available yet. Please choose another task and try again.");
        }

        try
        {
            driver.navigate().to("https://www.condor.club/download?id=" + taskID);
        } catch (TimeoutException ignored) {}

        if (!waitForDownload(downloadDirectory, ".fpl"))
            throw new RuntimeException("Unable to download the flight plan for task " + taskCode +
                    ". A timeout occurred. Please try again.");

        statusProvider.updateStatus(" ... Downloaded flight plan for task " + taskCode + ".");

        Path destDir = ApplicationFolderManager.getFlightPlanFolder(condorVersion);
        Path[] destFile = {null};
        try (Stream<Path> paths = Files.walk(downloadDirectory))
        {
            paths.filter(Files::isRegularFile)
                    .filter(path -> path.toFile().getName().endsWith((".fpl")))
                    .forEach(sourceFile ->
            {
                try
                {
                    String fileName = sourceFile.toFile().getName();
                    String newFileName = taskCode + "_" + fileName;
                    String alternateName = fileName.substring(0,fileName.indexOf(".fpl")) + "_" + taskCode + ".fpl";
                    destFile[0] = destDir.resolve(downloadDirectory.relativize(sourceFile));
                    Files.createDirectories(destFile[0].getParent());
                    Files.copy(sourceFile, Paths.get(destFile[0].getParent().toString(),alternateName), REPLACE_EXISTING);
                    Files.move(sourceFile, Paths.get(destFile[0].getParent().toString(),newFileName), REPLACE_EXISTING);
                } catch (IOException e)
                {
                    logger.log(Level.SEVERE, "Failed to move flight plan from the download directory.", e);
                    throw new RuntimeException("Failed to move flight plan file from " + downloadDirectory + " to " +
                            destDir + ". Check that you have read/write permissions on these directories and try " +
                            "again.");
                }
            });

        } catch (IOException e)
        {
            logger.log(Level.SEVERE, "Failed to find the flight plan in the download directory.", e);
            throw new RuntimeException("There was a problem finding the flight plan in the download location. " +
                    "Check that you have read/write permissions on the directory " + downloadDirectory +
                    ".\n" + e.getMessage());
        }

        statusProvider.updateStatus("Flight plan moved to the Condor flight plan folder.");
        driver.navigate().to(taskPageURL);
        waitForPageToLoadAndCheckResultThrowingException(driver, "#" + taskCode, "\"0 tasks\"", "Task page");

    }

    private boolean waitForDownload(Path pathToCheck, String portionOfFileNameToLookFor)
    {
        boolean found = false;
        int timeoutInSeconds = 60; // Timeout after 60 seconds
        int elapsedTime = 0;

        try
        {
            while (!found && elapsedTime < timeoutInSeconds)
            {
                try (Stream<Path> files = Files.walk(pathToCheck))
                {
                    found = files.anyMatch(path -> path.toFile().getName().contains(portionOfFileNameToLookFor));
                }
                if (!found)
                {
                    Thread.sleep(1000); // Wait for 1 second before checking again
                    elapsedTime++;
                }
            }
        } catch (InterruptedException | IOException e)
        {
            logger.log(Level.SEVERE, "Download directory not found or download was interrupted.", e);
            throw new RuntimeException("Download directory" + pathToCheck + " not found or the download was " +
                    "interrupted. Check the permissions on the directory and try again.");
        }
        return found;
    }

    String getCondorClubTaskIDFromURL(WebDriver driver)
    {
        if (driver == null)
            throw new IllegalArgumentException("The WebDriver can't be null.");
        String currentURL = driver.getCurrentUrl();
        if (currentURL == null)
            throw new RuntimeException("Current URL can't be null.");

        String startString = "https://www.condor.club/task/";
        int taskIdStart = startString.length();
        if (currentURL.contains("?"))
            return currentURL.substring(taskIdStart, currentURL.indexOf("?"));
        return currentURL.substring(taskIdStart);
    }

    private void downloadGhosts(WebDriver driver)
    {
        if (numberToDownload <= 0)
            return;

        statusProvider.updateStatus("Looking for " + numberToDownload + " ghost flight track"
                + (numberToDownload > 1 ? "s" : "") + " to download...");
        int[] count = {0};
        logger.log(Level.FINE,"Best times source: " + driver.getCurrentUrl());
        List<GhostData> matches = findGhostIDs(driver, numberToDownload);
        statusProvider.updateStatus("Found " + matches.size() + " matching flight track"
                + (matches.size() > 1 ? "s." : "."));
        matches.forEach(ghostData ->
        {
            if (downloadGhostZipFile(ghostData, driver))
                count[0]++;
        });
        if (count[0] == 0)
            statusProvider.updateStatus("All ghost flight tracks already exist and won't be downloaded again " +
                    "OR the download of ghost tracks for this task is not yet enabled " +
                    "OR there are no ghost tracks to download.");
        else if (count[0] < numberToDownload)
            statusProvider.updateStatus("Only downloaded " + count[0] +
                    " flight track" + (count[0] > 1 ? "s" : "") + " as that was all there was " +
                    "OR the other ghost flight tracks were previously downloaded.");
        else
            statusProvider.updateStatus("Was able to downloaded " + count[0] +
                    " ghost flight track" + (count[0] > 1 ? "s." : "."));

        extractGhostFilesFromZipFiles(matches, downloadDirectory, ghostTaskFolder, taskCode);
        deleteZipFiles(downloadDirectory);
        if (isCopyGhostsToFlightTrackFolderSelected)
            copyGhostFilesToFlightTrackFolder(ghostTaskFolder);
    }

    private WebDriver getBestTimesForTask(WebDriver driver)
    {
        String url = driver.getCurrentUrl();
        if (url == null)
            throw new RuntimeException("Could not find the URL for the Best Times page for the task.");

        String taskID = null;
        Pattern pattern = Pattern.compile("task/(\\d+)$");
        Matcher matcher = pattern.matcher(url);
        if (matcher.find()) {
            taskID = matcher.group(1);
        }
        if (taskID == null) {
            throw new RuntimeException("Could not find the task ID from the URL " + url);
        }

        String bestTimesPageURL = findBestTimesPageURL(driver, taskID);
        driver.get(bestTimesPageURL);
        waitForPageToLoadAndCheckResultThrowingException(driver,"Replay the race!","No result yet!","Best Performances or Race Results");
        statusProvider.updateStatus("Found the best times list...");
        return driver;
    }

    private String findBestTimesPageURL(WebDriver driver, String id)
    {
        String competitionIndicatorString ="This task has been used in a competition.";
        String pageSource = driver.getPageSource();
        if (pageSource == null || pageSource.isEmpty())
            throw new IllegalArgumentException("Page source can't be null");

        boolean wasUsedInCompetition = pageSource.contains(competitionIndicatorString);
        String bestTimesPageURL = "https://www.condor.club/task/" + id + "?tab=besttimes";
        if (wasUsedInCompetition && isCopyGhostsFromCompetitionSelected)
        {
            WebElement link = driver.findElement(By.partialLinkText(competitionIndicatorString));
            bestTimesPageURL = "https://www.condor.club" +link.getDomAttribute("href") + "?tab=results";
            statusProvider.updateStatus("Using competition results.");
        }
        return bestTimesPageURL;
    }

    private void copyGhostFilesToFlightTrackFolder(Path sourceDir)
    {

        Path destDir = ApplicationFolderManager.getFlightTracksFolder(condorVersion);
        try (Stream<Path> paths = Files.walk(sourceDir))
        {
            paths.filter(Files::isRegularFile).forEach(sourceFile ->
            {
                try
                {
                    Path destFile = destDir.resolve(sourceDir.relativize(sourceFile));
                    Files.createDirectories(destFile.getParent());
                    Files.copy(sourceFile, destFile, REPLACE_EXISTING);
                } catch (IOException e)
                {
                    logger.log(Level.SEVERE, "Failed to copy ghost tracks.", e);
                    throw new RuntimeException("Failed to copy ghost tracks to the flight tracks folder.");
                }
            });

            statusProvider.updateStatus("All existing and/or new ghost flight tracks copied successfully to " +
                    "the flight track folder: " + destDir);
        } catch (IOException e)
        {
            logger.log(Level.SEVERE, "Failed to access the folder ghost folder.", e);
            throw new RuntimeException("Failed to access the folder " + sourceDir + "\n" + e.getMessage());
        }

    }

    private boolean downloadGhostZipFile(GhostData ghostData, WebDriver driver)
    {
        if (ghostFileAlreadyExists(ghostData))
        {
            statusProvider.updateStatus("Ghost file with ID " + ghostData.fileID + " already exists and won't be downloaded.");
            return false;
        }
        try
        {
            driver.navigate().to("https://www.condor.club/download?res=" + ghostData.fileID);
        } catch (TimeoutException ignored)
        {
        }
        boolean success = waitForDownload(downloadDirectory, ghostData.fileID);
        if (success)
            statusProvider.updateStatus("Flight track for flight ID " + ghostData.fileID + " (" +ghostData.contestNumber + ") downloaded.");
        else
            statusProvider.updateStatus(Level.WARNING, "Not able to download flight track for flight ID " +
                    ghostData.fileID + ". A timeout occurred.");
        return success;
    }

    private boolean ghostFileAlreadyExists(GhostData ghostData)
    {
        boolean found;
        try (Stream<Path> files = Files.walk(ghostFolderPath))
        {
            found = files.anyMatch(path -> path.toFile().getName().contains(ghostData.fileID));
        } catch (IOException e)
        {
            logger.log(Level.SEVERE, "Problem walking the ghost folder path.", e);
            throw new RuntimeException("Problem walking the ghost folder path " + ghostFolderPath);
        }
        return found;
    }

}
