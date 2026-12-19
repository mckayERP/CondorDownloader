module org.mckayerp.condor_downloader {
    requires javafx.controls;
    requires javafx.fxml;
    requires javafx.web;
    requires org.seleniumhq.selenium.firefox_driver;
    requires java.datatransfer;
    requires java.management;
    requires org.apache.commons.configuration2;
    requires java.logging;
    requires org.apache.commons.io;
    requires org.commonmark;
    requires org.jspecify;
    requires com.google.common;
    requires org.apache.commons.logging;

    opens org.mckayerp.condor_downloader to javafx.fxml, org.mockito;
    exports org.mckayerp.condor_downloader;
}