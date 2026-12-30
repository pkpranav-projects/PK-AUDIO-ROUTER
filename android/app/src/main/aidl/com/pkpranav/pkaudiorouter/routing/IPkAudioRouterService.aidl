package com.pkpranav.pkaudiorouter.routing;

interface IPkAudioRouterService {
    // Transaction code reserved by Shizuku to shut down the UserService.
    void destroy() = 16777114;

    int resolveMediaStrategyId() = 1;

    // Returns 0 on success, non-zero AudioSystem error otherwise; throws message on failure.
    String applyCombinedOutputs(int strategyId, in int[] types, in String[] addresses) = 2;

    String restoreDefaultRouting(int strategyId) = 3;

    int queryVolumeBehavior(int type, String address) = 4;
}
