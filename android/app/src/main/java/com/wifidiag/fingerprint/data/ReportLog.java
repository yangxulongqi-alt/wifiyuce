package com.wifidiag.fingerprint.data;

/** 一条网络上报记录，对应 report_log 表。 */
public class ReportLog {

    public long id;
    public String protocol = "";
    public String target = "";
    public boolean success;
    public String message = "";
    public long latencyMs;
    public long reportedAt;

    public ReportLog() {
    }

    public ReportLog(String protocol, String target, boolean success,
                     String message, long latencyMs, long reportedAt) {
        this.protocol = protocol;
        this.target = target;
        this.success = success;
        this.message = message;
        this.latencyMs = latencyMs;
        this.reportedAt = reportedAt;
    }
}
