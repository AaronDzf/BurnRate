const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function sampleVehicle(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    year: 2022,
    make: "Honda",
    model: "Civic",
    trim: "2.0L CVT",
    vehicleRole: "PERSONAL",
    fuelType: "REGULAR",
    factoryCityLPer100Km: 7.8,
    factoryHwyLPer100Km: 6.0,
    factoryCombinedLPer100Km: 7.0,
    calibratedLPer100Km: 7.2,
    idleBurnLPerHour: 0.75,
    lastOdometerKm: 42100.0,
    primary: true,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function sampleTrip(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    vehicleId: "veh_1",
    vehicleLabel: "2022 Honda Civic",
    originLabel: "Union Station, Toronto",
    destinationLabel: "Pearson Airport, Mississauga",
    distanceKm: 27.4,
    durationSeconds: 1840,
    idleSeconds: 260,
    fuelUsedLitres: 2.15,
    idleFuelLitres: 0.05,
    fuelPricePerLitreLocal: 1.559,
    currencyCode: "CAD",
    totalCostLocal: 3.35,
    effectiveLPer100Km: 7.85,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function sampleFillUp(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    vehicleId: "veh_1",
    odometerKm: 42550.0,
    litres: 36.2,
    pricePerLitreLocal: 1.549,
    currencyCode: "CAD",
    totalPaidLocal: 56.07,
    stationName: "Shell #412 Spadina",
    normalizedStationBrand: "Shell",
    computedLPer100Km: 8.04,
    source: "AI_PHOTO_SCAN",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function samplePreferences(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    accountType: "INDIVIDUAL",
    regionProfileId: "CA_METRIC",
    distanceUnit: "KM",
    efficiencyUnit: "L_PER_100KM",
    fuelVolumeUnit: "LITRE",
    currencyCode: "CAD",
    currencySymbol: "$",
    defaultFuelPricePerLitreLocal: 1.559,
    preferredFuelGrade: "REGULAR",
    routePriority: "CHEAPEST",
    avoidTolls: false,
    avoidHighways: false,
    avoidFerries: false,
    pinnedStationBrands: ["Shell"],
    brandFillCounts: { Shell: 3 },
    restrictToPreferredBrands: true,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function sampleSavedRoute(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    name: "Home to Office",
    originLabel: "200 King St W, Toronto",
    originLat: 43.6476,
    originLon: -79.3867,
    destinationLabel: "100 Queens Quay E, Toronto",
    destinationLat: 43.6442,
    destinationLon: -79.3692,
    avoidTolls: true,
    avoidHighways: false,
    avoidFerries: true,
    createdAtEpochMs: Date.now() - 2000,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function sampleReceipt(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    stationName: "Costco Gas #104",
    normalizedStationBrand: "Costco",
    pricePerLitreLocal: 1.489,
    displayUnitPrice: 1.489,
    volumeUnit: "LITRE",
    fuelVolumeLitres: 44.2,
    totalPaidLocal: 65.81,
    currencyCode: "CAD",
    receiptDateEpochMs: Date.now() - 86400000,
    appliedTripCount: 0,
    source: "AI_PHOTO_SCAN",
    notes: "",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

test("Unauthenticated context: cannot read or write any user subcollection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("vehicles").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("vehicles").doc("veh_1").set(sampleVehicle(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("preferences").doc("profile").set(samplePreferences(ALICE_UID))
  );
});

test("Cross-user isolation: Alice cannot read or write Bob's vehicles, trips, fillups, or preferences", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const bobDb = ctx.firestore();
    await bobDb.collection("users").doc(BOB_UID).collection("vehicles").doc("veh_b").set(sampleVehicle(BOB_UID));
    await bobDb.collection("users").doc(BOB_UID).collection("trips").doc("trip_b").set(sampleTrip(BOB_UID));
    await bobDb.collection("users").doc(BOB_UID).collection("preferences").doc("profile").set(samplePreferences(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("vehicles").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("vehicles").doc("veh_b").get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("vehicles").doc("veh_b").update({
      calibratedLPer100Km: 9.0,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("trips").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("preferences").doc("profile").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("receipts").get());
});

test("Owner CRUD & partial updates: Vehicles, Trips, FillUps, and Preferences succeed with Kotlin-aligned payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  // Create vehicle with optional nickname
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("vehicles").doc("veh_1").set(
      sampleVehicle(ALICE_UID, { nickname: "Daily Commuter" })
    )
  );

  // Partial update on vehicle (nickname, efficiency & primary switch)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("vehicles").doc("veh_1").update({
      nickname: "Winter Outback",
      calibratedLPer100Km: 7.65,
      lastOdometerKm: 42550.0,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field or immutable createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("vehicles").doc("veh_1").update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("vehicles").doc("veh_2").set({
      ...sampleVehicle(ALICE_UID),
      id: "veh_2",
    })
  );

  // Create trip (with v2 versioned schema, route polyline & initial estimate) & delete test
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("trips").doc("trip_1").set(
      sampleTrip(ALICE_UID, {
        tripNumber: 1,
        schemaVersion: 2,
        plannedRouteLabel: "Route A (Gardiner Expy)",
        estimatedDistanceKm: 26.8,
        estimatedDurationSeconds: 1680,
        estimatedCostLocal: 3.12,
        routePointsEncoded: "43.645300,-79.380600;43.677700,-79.624800",
        createdAtEpochMs: Date.now() - 2000,
        startedAtEpochMs: Date.now() - 2402000,
        endedAtEpochMs: Date.now() - 2000,
        failSafeNote: "GPS Fail-Safe & A->B Back-Test: adjusted distance to 27.4 km road route (40m phone clock).",
        wasFailSafeAdjusted: true,
      })
    )
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("trips").doc("trip_del").set(
      sampleTrip(ALICE_UID, { tripNumber: 2, schemaVersion: 2 })
    )
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("trips").doc("trip_del").delete()
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("fillups").doc("fill_1").set(sampleFillUp(ALICE_UID))
  );

  // Create & update preferences (station brand learning)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("profile").set(samplePreferences(ALICE_UID))
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("profile").update({
      pinnedStationBrands: ["Shell", "Costco"],
      brandFillCounts: { Shell: 3, Costco: 1 },
      restrictToPreferredBrands: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Partial fuel-rate update on trip from a saved receipt succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("trips").doc("trip_1").update({
      fuelPricePerLitreLocal: 1.489,
      totalCostLocal: 3.2,
      currencyCode: "CAD",
      wasFailSafeAdjusted: true,
      failSafeNote: "Receipt rate applied (Costco Gas #104 @ $1.489/L)",
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Updating immutable trip distanceKm fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("trips").doc("trip_1").update({
      distanceKm: 99.0,
      updatedAt: new Date(Date.now() - 300),
    })
  );

  // Saved receipts create, update applied range, list & delete
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("receipts").doc("rcpt_1").set(sampleReceipt(ALICE_UID))
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("receipts").doc("rcpt_1").update({
      appliedFromEpochMs: Date.now() - 7 * 86400000,
      appliedToEpochMs: Date.now() - 1000,
      appliedTripCount: 3,
      updatedAt: new Date(Date.now() - 400),
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("receipts").get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("receipts").doc("rcpt_1").delete()
  );

  // Saved routes CRUD & isolation check
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("saved_routes").doc("sr_1").set(sampleSavedRoute(ALICE_UID))
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("saved_routes").doc("sr_1").update({
      avoidHighways: true,
      updatedAt: new Date(Date.now() - 350),
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("saved_routes").get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("saved_routes").doc("sr_1").delete()
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("saved_routes").get());

  // Preferences update for accountType & road avoidances
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("profile").update({
      accountType: "BUSINESS_GROUP",
      avoidTolls: true,
      avoidHighways: true,
      avoidFerries: true,
      updatedAt: new Date(Date.now() - 300),
    })
  );

  // List queries succeed on empty or populated subcollections
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("vehicles").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("trips").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("fillups").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("preferences").get());
});

test("Validation & Timestamp bounds: reject tampered future timestamp and out-of-range values", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("vehicles")
      .doc("veh_future")
      .set(sampleVehicle(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("fillups")
      .doc("fill_bad")
      .set(sampleFillUp(ALICE_UID, { litres: -5.0 }))
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("receipts")
      .doc("rcpt_bad")
      .set(sampleReceipt(ALICE_UID, { pricePerLitreLocal: 0.0 }))
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("saved_routes")
      .doc("sr_bad")
      .set(sampleSavedRoute(ALICE_UID, { originLat: 199.0 }))
  );
});
