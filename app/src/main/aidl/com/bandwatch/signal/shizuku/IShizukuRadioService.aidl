package com.bandwatch.signal.shizuku;

interface IShizukuRadioService {
    /** Latest radio details, in the same order as the requested subscriptions. See RadioDetails. */
    String[] readSubscriptions(in int[] subIds) = 1;

    /** Grants the app WRITE_SECURE_SETTINGS and refuses any other permission. Returns why it failed, or null. */
    String grantPermission(String packageName, String permission) = 2;

    /** Shizuku calls this code to end the process. */
    void destroy() = 16777114;
}
