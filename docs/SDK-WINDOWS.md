# JXPalmAPI.dll — distilled reference

Source: vendor `JXPalmAPI.h` (Apr 2023), the C# sample (`VeinSDK.cs` / `VeinDev.cs`), and
`Palm SDK For Windows_en.pdf`. All of it is mirrored in `Interop/JXPalmNative.cs`.

## Model / transport

| | |
|---|---|
| Module | PV915 (also PV910A/B) |
| USB IDs | PV910A `A7A9:0617` (index 0), PV910B `A7A9:0618` (index 1), **PV915 `A7A9:0619` (index 2)** |
| Driver | WinUSB via Zadig; `libusb-1.0.dll` must sit next to `JXPalmAPI.dll` |
| Calling convention | `__stdcall` (P/Invoke default on Windows) |

## Buffer sizes

| Buffer | Bytes | Notes |
|---|---|---|
| Image | 480 × 640 = 307 200 | 8‑bit greyscale, 1 byte/pixel |
| Raw feature | 102 400 | one per capture during enrolment |
| Verify feature | 40 960 | produced by a `captureType = 2` capture |
| Registration template | 10 240 | output of `JXPalm_MergeTemplates`; **this is what you persist** |

## Lifecycle

```
JXPalm_GetVersion(buf,64)
JXPalm_Init(maxUsers /*0..10000*/, &handle)      // inits algorithm lib + in-memory 1:N store
JXPalm_GetDeviceCount(&n)
JXPalm_OpenDevice(2, handle)                      // 2 = PV915; fall back to 0 / 1
JXPalm_SetParameter(handle, 3001, [1], 1)        // sensor / IR ON
   ... operate ...
JXPalm_SetParameter(handle, 3001, [0], 1)        // OFF
JXPalm_CloseDevice(handle)
JXPalm_Terminate(handle)
```

## Preview & positioning

- `JXPalm_GetImg(handle, buf, 307200)` — image only, cheap; drive the preview with it.
  Returns `-5` if the firmware doesn't support it.
- `JXPalm_GetPalmHeight(handle, &mm)` — 30–400 mm; `>= 400` ≈ no palm. Usable band ~60–150 mm
  (±10 mm error, guidance only).

## Enrol (5‑shot merge)

```
for i in 0..4:
    JXPalm_CapturePalmImageAndTemplate(handle, img, 307200, 1 /*raw*/,
        raw, &rawLen, ver, &verLen, &quality, roi[8])
    if ret == 0 && quality >= 80:  copy raw -> slot[i]
JXPalm_MergeTemplates(handle, slots, 5, reg /*10240*/, &regLen)   // reg[0..regLen] = template
```

## Match

- **1:1** `JXPalm_Verify(handle, reg, regLen, ver, verLen, &score)` — `score` 0‑100, **≥ 65 = same palm**.
- **1:N (built‑in store)**
  - `JXPalm_addUser(handle, userId>0, reg)` / `JXPalm_delUser` / `JXPalm_clearUsers`
  - `JXPalm_getUserCount` / `JXPalm_queryUser` / `JXPalm_getUserList`
  - `JXPalm_identity(handle, ver, &bestId, &score)` — top‑1; match when `bestId>0 && score>=65`
  - store is **RAM only** — persist templates yourself and re‑`addUser` on startup

## Return codes

| | | | |
|---|---|---|---|
| 0 OK | −1 fail | −2 no device | −3 null ptr |
| −4 bad param | −5 unsupported | −7 bad handle | −8 no palm |
| −9 out of memory | −13 extract failed | −15 bad template | −19 open failed |
| −30 palm too close | −31 palm too far | −40 USB init | **−41 USB permission (no WinUSB driver)** |
| −42 USB timeout | −43 USB packet | −44 USB transfer | −60 file not found |

`-8 / -13 / -15 / -30 / -31` are treated as *transient* (retry the frame); anything else is a hard error.
