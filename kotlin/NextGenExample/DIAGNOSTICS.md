# NextGen SDK diagnostic build

This branch is for experiments with the official Google sample and its public test ad units only.
It uses the same Ads SDK dependency (1.7.0) and the original initialization/configuration
sequence, with an explicit one-shot diagnostic screen instead of the upstream splash flow.

- Package: `com.example.nextgenexample.diagnostic`
- Version: `1.0-diag1`
- The original `com.example.nextgenexample` APK and build branch are unchanged.
- The diagnostic screen retains the sample's UMP consent flow. No SDK attempt is made unless
  UMP permits ad requests. It does not automatically request an app-open ad.
- A fresh process is needed for each test. The on-screen report displays PID and relative
  event timing, and is also logged under tag `NextGenDiag`.
- A normal return from `initialize` is distinct from receipt of its asynchronous callback.
  A callback that is not observed within 15 seconds is reported as an observation,
  not proof of failure. Late callbacks may still arrive.
- After `initialize` returns normally, `setRequestConfiguration` is attempted in the
  same order as the upstream example. Exceptions are reported instead of terminating
  the test activity. The original ad menu is available once the callback and request
  configuration have both succeeded (use test banner/interstitial examples only).
- Screenshot or copy the report before stopping the process. There is no persistent log
  stored by this diagnostic screen, no external reporting service, and no retry loop.

Compare runs under otherwise identical conditions. A consent failure makes that run
inconclusive; an ordinary ad network error is also not evidence of failed initialization.
This build does not claim that suppressing an optional SDK is universally compatible with
an application.
