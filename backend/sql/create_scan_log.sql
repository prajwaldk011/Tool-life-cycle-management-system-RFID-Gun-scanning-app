-- MySQL / MariaDB version
-- Run this once to create the scan log table

CREATE TABLE tbl_ScanLog (
    ScanID     INT           NOT NULL AUTO_INCREMENT PRIMARY KEY,
    RFID_tag   VARCHAR(100)  NOT NULL,
    ControlNo  VARCHAR(100)  NULL,
    ItemType   VARCHAR(100)  NULL,
    ItemName   VARCHAR(255)  NULL,
    Color      VARCHAR(100)  NULL,
    Status     VARCHAR(20)   NOT NULL,
    ScannedAt  DATETIME      NOT NULL DEFAULT NOW()
);

CREATE INDEX IX_ScanLog_ScannedAt ON tbl_ScanLog (ScannedAt DESC);
