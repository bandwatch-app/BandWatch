package com.bandwatch.signal.shizuku;

interface IShizukuRadioService {
    /** Latest radio details for one SIM, as JSON. See RadioDetails. */
    String read(int subId) = 1;

    /** Grants the app a development permission (WRITE_SECURE_SETTINGS). Returns why it failed, or null. */
    String grantPermission(String packageName, String permission) = 2;

    /** Shizuku calls this code to end the process. */
    void destroy() = 16777114;
}
