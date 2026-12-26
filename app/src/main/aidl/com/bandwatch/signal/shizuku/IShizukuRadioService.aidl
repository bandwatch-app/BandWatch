package com.bandwatch.signal.shizuku;

interface IShizukuRadioService {
    /** Latest radio details for one SIM, as JSON. See RadioDetails. */
    String read(int subId) = 1;

    /** Shizuku calls this code to end the process. */
    void destroy() = 16777114;
}
