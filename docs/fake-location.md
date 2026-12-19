# Fake Location Reverse Engineering

## Scope

This report covers the reference Fake Location 1.5.3 package, FL-Xposed 1.9, recovered DEX and framework samples, and the Android 17 reference device. It records observed contracts that guide MFLGA implementation and testing.

Reference identities:

| Component | Version | SHA-256 |
| --- | --- | --- |
| Fake Location | 1.5.3 (1703) | `87023A4E0866105689D01DAB8B4EE00325F58D9C5E96C65442EA796362A94DC2` |
| FL-Xposed | 1.9 (10) | `CA64E38E1390DF86260304865A20F576D0BD923099FFC9E9367CDCC3147177B4` |
| Framework archive | Android 17, API 37 | `016C7B843D52C69531F4713361076B40228F2FE49D0404F76E2BD4F5C7483306` |

## Package roles

Fake Location contains the user application and a system payload. FL-Xposed is a companion package loaded through its own Xposed path. The phone process participates in the service graph. System settings provide a shared readiness value for the companion.

## Package policy

The FL payload contains an obfuscated policy class with `isAllowMockPackage(String, String)`. The first argument identifies the candidate package. The decision is used for package eligibility in the mock location path. MFLGA hooks the method after class resolution and accepts every non null package name.

The policy path is version specific. A new FL release requires class, method, call site, and behavior review before compatibility claims.

## Binder services

The reference publishers expose these private service names:

```text
service_fl_ml
service_fl_mw
service_fl_na
service_fl_xp
```

FL publishes the first three from its system payload. FL-Xposed publishes `service_fl_xp` through its companion path. FL and the phone process consume the services during initialization and normal operation.

The reference Android 17 device exposed all four names to an ordinary observer during active simulation. Detector also probes `service_mock_location`; current evidence treats it as an additional observer signal. The four FL services remain a separate set.

Binder names and Binder handles represent separate stages. A service can travel through a direct handle path after publication, through a framework lookup, or through an application mediated route. Service registry output covers the public name table only.

## FL-Xposed readiness

The companion writes `Settings.Global` key `fl.xposed.status` during delayed initialization. The value is a wall clock timestamp. The reference reader compares it with the approximate boot time and checks the companion version before accepting the companion as ready.

The value follows the companion lifecycle. A retained timestamp carries historical state across package changes and boot events. Current readiness requires a fresh value, the expected companion package, and the reader's version gate.

## Payload path

The reference device uses `/data/fl` as a functional payload location. System and phone processes opened or mapped files under this path during simulation. Later feature paths can load payload components after initial startup. Directory presence therefore carries filesystem history and payload state. Current simulation state requires process and service observations alongside the path check.

## Location marker

Android location objects carry a mock marker through framework delivery and parceling. The marker and the actual coordinates follow separate fields. MFLGA's system hook clears the marker on the live object at the parcel boundary. Fresh known marked samples provide the correct control for verifying this path.

## Evidence and follow-up

The recovered samples describe the tested versions and device. They support the publisher, consumer, settings, and payload relationships above. They leave these work items for each new vendor build:

1. Reidentify the policy class and its decision call site.
2. Reconfirm all Binder publishers, consumers, and direct transfer paths.
3. Reconfirm the FL-XP timestamp writer, reader, and version gate.
4. Trace every system and phone payload load after process restart.
5. Repeat the Detector baseline, active run, and restored run on the target boot.

Raw APKs, recovered DEX, framework images, device identifiers, and captures remain local analysis inputs. The repository stores the findings and hashes only.
