/* ONE-TIME DATABASE SETUP for MoveKaki
   Writes the full structure into Firestore. Safe to run more than once:
   every document has a fixed ID, so running again just overwrites it.

   What it creates:
   - physios/test_physio
   - exercises/  (5 exercises with steps + AI checking rules)
   - linkCodes/  (codes for the test patients)
   - patients/test_patient   + assignments, sessions (with reps + angle timeline),
                               dailySummary, eq5d, messages
   - patients/patient_2      + assignments (no sessions yet)
*/
import { Timestamp, doc, writeBatch, type WriteBatch } from "firebase/firestore";
import { db } from "./firebase";

const PHYSIO_ID = "test_physio";
const DAY = 86400000;
const ts = (d: Date) => Timestamp.fromDate(d);
const daysAgo = (n: number, hour = 9, minute = 0) => {
    const d = new Date();
    d.setDate(d.getDate() - n);
    d.setHours(hour, minute, 0, 0);
    return d;
};
const dayId = (d: Date) =>
    `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;

/* ------------------------------ Exercises ------------------------------ */

const exercises = {
    knee_extension: {
        name: "Seated knee extension",
        bodyPart: "knee",
        level: "beginner",
        description: "Strengthens the thigh muscles after knee surgery.",
        cameraView: "side",
        safetyNotes: "Stop if you feel sharp pain.",
        equipment: ["chair"],
        steps: [
            { order: 1, text: "Sit tall with your back against the chair.", voice: "Sit tall with your back against the chair." },
            { order: 2, text: "Slowly straighten your knee.", voice: "Slowly straighten your knee." },
            { order: 3, text: "Hold for 2 seconds, then lower slowly.", voice: "Hold for two seconds, then lower slowly." },
        ],
        media: { videoUrl: null, thumbnailUrl: null },
        detection: {
            side: "right",
            countsReps: true,
            angles: [{ name: "knee", keypoints: ["right_hip", "right_knee", "right_ankle"], startMin: 80, startMax: 110, targetMin: 160, targetMax: 180 }],
            holdSeconds: 2,
            tempoSeconds: 3,
            maxTrunkLean: 15,
            corrections: [
                { when: "angle_below_target", message: "Try to straighten your leg a little more." },
                { when: "trunk_lean", message: "Keep your back against the chair." },
                { when: "too_fast", message: "Slow down a little." },
            ],
        },
        nextExerciseId: "mini_squat",
        multiplayer: true,
        pointsPerRep: 10,
    },
    mini_squat: {
        name: "Chair-supported mini squat",
        bodyPart: "knee",
        level: "intermediate",
        description: "Builds leg strength for standing and walking.",
        cameraView: "side",
        safetyNotes: "Hold the back of a sturdy chair. Do not bend your knees past your toes.",
        equipment: ["chair"],
        steps: [
            { order: 1, text: "Stand behind a chair and hold the backrest.", voice: "Stand behind a chair and hold the backrest." },
            { order: 2, text: "Bend your knees a little, keeping your back straight.", voice: "Bend your knees a little, keeping your back straight." },
            { order: 3, text: "Stand back up tall.", voice: "Stand back up tall." },
        ],
        media: { videoUrl: null, thumbnailUrl: null },
        detection: {
            side: "right",
            countsReps: true,
            angles: [{ name: "knee", keypoints: ["right_hip", "right_knee", "right_ankle"], startMin: 160, startMax: 180, targetMin: 110, targetMax: 140 }],
            holdSeconds: 1,
            tempoSeconds: 3,
            maxTrunkLean: 20,
            corrections: [
                { when: "angle_below_target", message: "Bend your knees a little more." },
                { when: "trunk_lean", message: "Keep your back straight." },
                { when: "too_fast", message: "Go down slowly." },
            ],
        },
        nextExerciseId: null,
        multiplayer: true,
        pointsPerRep: 15,
    },
    shoulder_raise: {
        name: "Shoulder forward raise",
        bodyPart: "shoulder",
        level: "beginner",
        description: "Improves shoulder movement for frozen shoulder or after injury.",
        cameraView: "side",
        safetyNotes: "Only raise as high as is comfortable.",
        equipment: [],
        steps: [
            { order: 1, text: "Stand or sit tall with your arm by your side.", voice: "Stand or sit tall with your arm by your side." },
            { order: 2, text: "Raise your arm forward and up slowly.", voice: "Raise your arm forward and up slowly." },
            { order: 3, text: "Lower it back down with control.", voice: "Lower it back down with control." },
        ],
        media: { videoUrl: null, thumbnailUrl: null },
        detection: {
            side: "left",
            countsReps: true,
            angles: [{ name: "shoulder", keypoints: ["left_hip", "left_shoulder", "left_elbow"], startMin: 0, startMax: 30, targetMin: 120, targetMax: 160 }],
            holdSeconds: 1,
            tempoSeconds: 3,
            maxTrunkLean: 10,
            corrections: [
                { when: "angle_below_target", message: "Try to lift your arm a little higher." },
                { when: "trunk_lean", message: "Keep your body upright." },
                { when: "too_fast", message: "Move a bit more slowly." },
            ],
        },
        nextExerciseId: "shoulder_band_raise",
        multiplayer: true,
        pointsPerRep: 10,
    },
    shoulder_band_raise: {
        name: "Shoulder raise with resistance band",
        bodyPart: "shoulder",
        level: "intermediate",
        description: "Adds light resistance to strengthen the shoulder.",
        cameraView: "side",
        safetyNotes: "Use a light band. Stop if you feel pain.",
        equipment: ["resistance band"],
        steps: [
            { order: 1, text: "Hold the band with both hands.", voice: "Hold the band with both hands." },
            { order: 2, text: "Raise your arms forward slowly.", voice: "Raise your arms forward slowly." },
            { order: 3, text: "Lower slowly with control.", voice: "Lower slowly with control." },
        ],
        media: { videoUrl: null, thumbnailUrl: null },
        detection: {
            side: "left",
            countsReps: true,
            angles: [{ name: "shoulder", keypoints: ["left_hip", "left_shoulder", "left_elbow"], startMin: 0, startMax: 30, targetMin: 110, targetMax: 150 }],
            holdSeconds: 1,
            tempoSeconds: 3,
            maxTrunkLean: 10,
            corrections: [
                { when: "angle_below_target", message: "Lift a little higher if you can." },
                { when: "trunk_lean", message: "Keep your body upright." },
                { when: "too_fast", message: "Move a bit more slowly." },
            ],
        },
        nextExerciseId: null,
        multiplayer: false,
        pointsPerRep: 15,
    },
    sit_to_stand: {
        name: "Sit to stand",
        bodyPart: "knee",
        level: "beginner",
        description: "Practises getting up from a chair safely.",
        cameraView: "side",
        safetyNotes: "Use a firm chair that will not slide.",
        equipment: ["chair"],
        steps: [
            { order: 1, text: "Sit near the front of a firm chair.", voice: "Sit near the front of a firm chair." },
            { order: 2, text: "Lean forward and stand up slowly.", voice: "Lean forward and stand up slowly." },
            { order: 3, text: "Sit back down with control.", voice: "Sit back down with control." },
        ],
        media: { videoUrl: null, thumbnailUrl: null },
        detection: {
            side: "right",
            countsReps: true,
            angles: [{ name: "knee", keypoints: ["right_hip", "right_knee", "right_ankle"], startMin: 70, startMax: 110, targetMin: 160, targetMax: 180 }],
            holdSeconds: null,
            tempoSeconds: 3,
            maxTrunkLean: 45,
            corrections: [
                { when: "angle_below_target", message: "Stand up fully." },
                { when: "trunk_lean", message: "Try not to lean too far forward." },
                { when: "too_fast", message: "Sit down slowly." },
            ],
        },
        nextExerciseId: null,
        multiplayer: true,
        pointsPerRep: 10,
    },
};

/* ------------------------------ Test session generator ------------------------------ */

/** Builds one realistic session: reps, angle timeline and corrections. */
function makeSession(seed: number, startedAt: Date, ex: (typeof exercises)["knee_extension"], targetReps: number) {
    const rand = () => { seed = (seed * 9301 + 49297) % 233280; return seed / 233280; };
    const rule = ex.detection.angles[0];
    const start = (rule.startMin + rule.startMax) / 2;
    const goingUp = rule.targetMin > rule.startMax;
    const reps: Record<string, unknown>[] = [];
    const values: number[] = [];
    const correctionLog: Record<string, unknown>[] = [];
    const intervalMs = 200;
    let t = 0;

    for (let r = 1; r <= targetReps; r++) {
        const fail = rand() < 0.2;
        const issue = !fail ? null : rand() < 0.6 ? "angle_below_target" : "trunk_lean";
        const peak = Math.round(issue === "angle_below_target"
            ? (goingUp ? rule.targetMin - 5 - rand() * 10 : rule.targetMax + 5 + rand() * 10)
            : rule.targetMin + rand() * (rule.targetMax - rule.targetMin));
        const heldSec = Math.round((issue ? 0.5 + rand() : 1.8 + rand() * 0.8) * 10) / 10;
        const durationSec = Math.round((3 + rand() * 1.5) * 10) / 10;
        const steps = Math.round((durationSec * 1000) / intervalMs);
        for (let i = 0; i < steps; i++) {
            const phase = Math.sin((Math.PI * i) / (steps - 1));
            values.push(Math.round(start + (peak - start) * phase + (rand() - 0.5) * 2));
        }
        if (issue) {
            const c = ex.detection.corrections.find(x => x.when === issue)!;
            correctionLog.push({ atSec: Math.round((t + durationSec / 2) * 10) / 10, type: issue, message: c.message });
        }
        reps.push({ rep: r, peakAngle: peak, heldSec, durationSec, correct: !issue, issue });
        t += durationSec;
    }

    const correctReps = reps.filter(r => r.correct).length;
    const durationSec = Math.round(t);
    return {
        exerciseName: ex.name,
        startedAt: ts(startedAt),
        endedAt: ts(new Date(startedAt.getTime() + durationSec * 1000)),
        durationSec,
        totalReps: targetReps,
        correctReps,
        accuracy: Math.round((correctReps / targetReps) * 100),
        avgAngle: Math.round(values.reduce((a, b) => a + b, 0) / values.length),
        minAngle: Math.min(...values),
        maxAngle: Math.max(...values),
        targetMin: rule.targetMin,
        targetMax: rule.targetMax,
        corrections: correctionLog.length,
        multiplayer: rand() < 0.3,
        partnerCount: 0,
        points: correctReps * ex.pointsPerRep,
        completed: true,
        reps,
        angleTimeline: { intervalMs, values },
        correctionLog,
        reviewed: false,
        physioNote: "",
        reviewedAt: null,
    };
}

/* ------------------------------ Setup ------------------------------ */

export async function setupDatabase() {
    const now = new Date();
    const ops: ((b: WriteBatch) => void)[] = [];

    // Physio
    ops.push(b => b.set(doc(db, "physios", PHYSIO_ID), {
        name: "Test Physio", email: "physio@example.com", clinic: "MoveKaki Clinic", createdAt: ts(daysAgo(30)),
    }));

    // Exercises
    for (const [id, ex] of Object.entries(exercises)) {
        ops.push(b => b.set(doc(db, "exercises", id), { ...ex, active: true, createdBy: PHYSIO_ID, createdAt: ts(daysAgo(30)), updatedAt: ts(now) }));
    }

    // Link codes
    ops.push(b => b.set(doc(db, "linkCodes", "K7M2QX"), { patientId: "test_patient", physioId: PHYSIO_ID }));
    ops.push(b => b.set(doc(db, "linkCodes", "T4WH9P"), { patientId: "patient_2", physioId: PHYSIO_ID }));

    // ---- test_patient: has a week of sessions ----
    const p1 = "test_patient";
    const sessionDays = [6, 5, 4, 2, 1, 0];               // days ago with a session
    const sessions = sessionDays.map((d, i) =>
    ({ id: `session_${i + 1}`, ...makeSession(100 + i * 17, daysAgo(d, 8 + (i % 3), 15 + i * 7), exercises.knee_extension, 10) }));

    // dailySummary from the sessions
    const daily: Record<string, { date: Timestamp; sessionsDone: number; totalReps: number; correctReps: number; activeMinutes: number; points: number }> = {};
    for (const s of sessions) {
        const d = s.startedAt.toDate();
        const id = dayId(d);
        const day0 = new Date(d); day0.setHours(0, 0, 0, 0);
        daily[id] ||= { date: ts(day0), sessionsDone: 0, totalReps: 0, correctReps: 0, activeMinutes: 0, points: 0 };
        daily[id].sessionsDone++;
        daily[id].totalReps += s.totalReps;
        daily[id].correctReps += s.correctReps;
        daily[id].activeMinutes = Math.round((daily[id].activeMinutes + s.durationSec / 60) * 10) / 10;
        daily[id].points += s.points;
    }
    const totalReps = sessions.reduce((n, s) => n + s.totalReps, 0);
    const totalCorrect = sessions.reduce((n, s) => n + s.correctReps, 0);
    const last = sessions[sessions.length - 1];

    ops.push(b => b.set(doc(db, "patients", p1), {
        name: "Test Patient", age: 72, gender: "female", condition: "Post knee replacement (right)",
        physioId: PHYSIO_ID, createdAt: ts(daysAgo(10)), uid: null, linkCode: "K7M2QX",
        lastActive: last.startedAt, fcmToken: null,
        pet: { name: "Kaki", fullness: 70, happiness: 85, level: 2, xp: 140, lastFedAt: last.startedAt },
        stats: {
            lastSessionAt: last.startedAt,
            sessionsCompleted: sessions.length,
            adherence7d: Math.min(100, Math.round((sessions.length / 10) * 100)), // assigned 5 days × 2 sets = 10 per week
            accuracy7d: Math.round((totalCorrect / totalReps) * 100),
            streak: 3,
            points: sessions.reduce((n, s) => n + s.points, 0),
            badges: 2,
        },
    }));
    ops.push(b => b.set(doc(db, "patients", p1, "assignments", "assign_1"), {
        exerciseId: "knee_extension", exerciseName: exercises.knee_extension.name, assignedBy: PHYSIO_ID, active: true,
        daysPerWeek: 5, setsPerDay: 2, targetReps: 10, targetAngleMin: null, targetAngleMax: null,
        reminderTime: "08:00", notes: "Go slowly, stop if it hurts.", source: "manual",
        startDate: ts(daysAgo(10)), endDate: ts(new Date(now.getTime() + 30 * DAY)), createdAt: ts(daysAgo(10)),
    }));
    for (const s of sessions) {
        const { id, ...data } = s;
        ops.push(b => b.set(doc(db, "patients", p1, "sessions", id), { assignmentId: "assign_1", exerciseId: "knee_extension", ...data }));
    }
    for (const [id, d] of Object.entries(daily)) {
        ops.push(b => b.set(doc(db, "patients", p1, "dailySummary", id), {
            ...d, sessionsTarget: 2, avgAccuracy: Math.round((d.correctReps / d.totalReps) * 100),
        }));
    }
    ops.push(b => b.set(doc(db, "patients", p1, "eq5d", "baseline_1"), {
        date: ts(daysAgo(10)), timepoint: "baseline",
        mobility: 3, selfCare: 2, usualActivities: 3, painDiscomfort: 3, anxietyDepression: 2, vas: 55, index: 0.62,
    }));
    ops.push(b => b.set(doc(db, "patients", p1, "messages", "message_1"), {
        from: "physio", text: "Welcome to MoveKaki! Start with your knee exercises this week.", createdAt: ts(daysAgo(10, 10)), read: true,
    }));

    // ---- patient_2: assigned but has not started ----
    const p2 = "patient_2";
    ops.push(b => b.set(doc(db, "patients", p2), {
        name: "Sample Patient Two", age: 68, gender: "male", condition: "Frozen shoulder (left)",
        physioId: PHYSIO_ID, createdAt: ts(daysAgo(3)), uid: null, linkCode: "T4WH9P",
        lastActive: null, fcmToken: null,
        pet: { name: "Kaki", fullness: 50, happiness: 50, level: 1, xp: 0, lastFedAt: null },
        stats: { lastSessionAt: null, sessionsCompleted: 0, adherence7d: 0, accuracy7d: 0, streak: 0, points: 0, badges: 0 },
    }));
    ops.push(b => b.set(doc(db, "patients", p2, "assignments", "assign_1"), {
        exerciseId: "shoulder_raise", exerciseName: exercises.shoulder_raise.name, assignedBy: PHYSIO_ID, active: true,
        daysPerWeek: 3, setsPerDay: 1, targetReps: 10, targetAngleMin: null, targetAngleMax: null,
        reminderTime: "09:00", notes: "", source: "manual",
        startDate: ts(daysAgo(3)), endDate: ts(new Date(now.getTime() + 28 * DAY)), createdAt: ts(daysAgo(3)),
    }));

    // Write in batches (max 500 per batch)
    for (let i = 0; i < ops.length; i += 400) {
        const batch = writeBatch(db);
        ops.slice(i, i + 400).forEach(op => op(batch));
        await batch.commit();
    }
    console.log(`[Setup] Done. Wrote ${ops.length} documents to Firestore.`);
}