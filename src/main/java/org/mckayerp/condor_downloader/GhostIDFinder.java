package org.mckayerp.condor_downloader;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GhostIDFinder
{

    public static List<GhostData> findGhostIDs(WebDriver driver, int numberToFind)
    {
        String bestPerformancePageSource = driver.getPageSource();
        if (bestPerformancePageSource == null)
            throw new RuntimeException("Best Performance page source was null.");

        List<GhostData> matches = new ArrayList<>();
        String regexPattern = "/download\\?res=(\\d+)";
        Pattern pattern = Pattern.compile(regexPattern);
        Matcher matcher = pattern.matcher(bestPerformancePageSource);

        int countMatched = 0;
        while (matcher.find() && countMatched < numberToFind)
        {
            String fileID = matcher.group(1);
            matches.add(new GhostData(fileID,findContestNumber(fileID, driver))); // Add the matched group (res value)
            countMatched++;
        }

        return matches;
    }

    private static String findContestNumber(String fileID, WebDriver driver) {

        WebElement downloadLink = driver.findElement(By.cssSelector("a[href*='/download?res=" + fileID +"']"));
        WebElement linkDiv = downloadLink.findElement(By.xpath("./.."));
        WebElement rowDiv = linkDiv.findElement(By.xpath("./.."));
        List<WebElement> row = rowDiv.findElements(By.xpath("./child::*"));
        return row.get(3).getText();

    }

}
