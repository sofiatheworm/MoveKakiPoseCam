import { Timestamp, addDoc, collection, collectionGroup, deleteDoc, doc, getDocs, onSnapshot, orderBy, query, serverTimestamp, setDoc, updateDoc, where, writeBatch, type DocumentData, type QueryDocumentSnapshot } from "firebase/firestore";
import { createContext, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { db } from "./firebase";

/* ==================== config ==================== */

/* App-wide settings. Change PHYSIO_ID to the signed-in physio once login is added. */
const PHYSIO_ID = "test_physio";
/** Accuracy (%) on an exercise that triggers an AI "next exercise" suggestion. */
const AI_THRESHOLD = 80;
/** Sessions of the same exercise (last 14 days) needed before suggesting. */
const AI_MIN_SESSIONS = 5;
/** Adherence target used for labels (%). */
const ADHERENCE_TARGET = 80;

/* ==================== types ==================== */

/* Data shapes. They match the Firestore structure (see setupDatabase.ts). */

type View =
    | "overview" | "patients" | "patient" | "session" | "analytics" | "research"
    | "library" | "exercise" | "exerciseView" | "prescriptions" | "messages" | "alerts" | "settings";

type AngleRule = { name: string; keypoints: string[]; startMin: number; startMax: number; targetMin: number; targetMax: number };

type Correction = { when: string; message: string };

type Exercise = {
    id: string; name: string; bodyPart: string; level: string; description: string; cameraView: string;
    steps: { order: number; text: string; voice: string }[]; safetyNotes: string; equipment: string[];
    media: { videoUrl: string | null; thumbnailUrl: string | null };
    detection: { side: string; countsReps: boolean; angles: AngleRule[]; holdSeconds: number | null; tempoSeconds: number | null; maxTrunkLean: number | null; corrections: Correction[] };
    nextExerciseId: string | null; multiplayer: boolean; pointsPerRep: number; active: boolean;
};

type Assignment = {
    id: string; patientId: string; exerciseId: string; exerciseName: string; active: boolean;
    daysPerWeek: number; setsPerDay: number; targetReps: number; targetAngleMin: number | null; targetAngleMax: number | null;
    reminderTime: string; notes: string; source: string; startDate: Date | null; endDate: Date | null; createdAt: Date | null;
};

/** EQ-5D-5L form, in the app's field names (patients/{id}/eq5d). date = filledAt. */
type EQ5D = { id: string; patientId: string; date: Date | null; timepoint: string; mobility: number; selfCare: number; usualActivities: number; pain: number; anxiety: number; vas: number; index: number | null; healthState: string; valueSet: string };

type Suggestion = { id: string; patientId: string; assignmentId: string; fromExerciseId: string; toExerciseId: string; accuracy: number; reason: string; status: "pending" | "approved" | "rejected"; createdAt: Date | null };

/** One repetition. The app saves only an accuracy per rep (repAccuracies); the other fields are optional extras. */
type Rep = { rep: number; accuracy?: number; peakAngle?: number; heldSec?: number; durationSec?: number; correct?: boolean; issue?: string | null };

type Session = {
    id: string; patientId: string; assignmentId: string; exerciseId: string; exerciseName: string; startedAt: Date | null; endedAt: Date | null;
    durationSec: number; totalReps: number; targetReps: number | null; correctReps: number; hasCorrectReps: boolean; accuracy: number;
    repAccuracies: number[]; avgAngle: number | null; minAngle: number | null; maxAngle: number | null; targetAngle: number | null;
    targetMin: number | null; targetMax: number | null; corrections: number; multiplayer: boolean; partnerCount: number; points: number; completed: boolean;
    score: number | null; scoreBreakdown: { form: number; reps: number; range: number } | null;
    reps: Rep[]; angleTimeline: { intervalMs: number; values: number[] }; correctionLog: { atSec: number; type: string; message: string }[];
    reviewed: boolean; physioNote: string; reviewedAt: Date | null;
};

/** What the pages show for one patient. Everything except the profile fields is
    calculated live from sessions + assignments, so every page always agrees. */
type Patient = {
    id: string; name: string; call: string; age: number; gender: string; program: string; physioId: string;
    linkCode: string; linked: boolean; createdAt: Date | null;
    assignments: Assignment[]; exercise: string;
    sessions: Session[]; unreviewed: number;
    adherence: number | null; accuracy: number | null; lastDate: Date | null; last: string; status: string;
    sessionsCompleted: number; points: number; badges: number | null; streak: number;
    eqBaseline: EQ5D | null; eqLatest: EQ5D | null;
    initials: string; tone: string; raw: Record<string, unknown>;
};

type Message = { id: string; from: string; text: string; createdAt: Date | null };
type DbState = "loading" | "live" | "error";

/* ==================== utils ==================== */

/* Small helpers: number/date formatting and file downloads. */

/* eslint-disable @typescript-eslint/no-explicit-any */
const toDate = (x: any): Date | null => {
    if (!x) return null;
    if (typeof x.toDate === "function") return x.toDate();
    if (x instanceof Date) return x;
    if (typeof x === "number" || typeof x === "string") { const d = new Date(x); return isNaN(d.getTime()) ? null : d; }
    return null;
};
const num = (x: any, f = 0) => (x === null || x === undefined || x === "" || !Number.isFinite(Number(x)) ? f : Number(x));
const numOrNull = (x: any) => (x === null || x === undefined || x === "" || !Number.isFinite(Number(x)) ? null : Number(x));
const str = (x: any, f = "") => (x === null || x === undefined ? f : String(x));
/* eslint-enable @typescript-eslint/no-explicit-any */

const DAY = 86400000;
const startOfDay = (d: Date) => { const x = new Date(d); x.setHours(0, 0, 0, 0); return x; };
const dayKey = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
const fmtShort = (d: Date) => d.toLocaleDateString("en-SG", { day: "numeric", month: "short" });
const fmtDate = (d: Date | null) => (d ? d.toLocaleDateString("en-SG", { day: "numeric", month: "long", year: "numeric" }) : "—");
const fmtTime = (d: Date) => d.toLocaleTimeString("en-SG", { hour: "numeric", minute: "2-digit" });
function fmtRelative(d: Date | null) {
    if (!d) return "No sessions yet";
    const days = Math.round((startOfDay(new Date()).getTime() - startOfDay(d).getTime()) / DAY);
    if (days <= 0) return `Today, ${fmtTime(d)}`;
    if (days === 1) return `Yesterday, ${fmtTime(d)}`;
    if (days < 7) return `${days} days ago`;
    return fmtShort(d);
}
const pct = (n: number | null) => (n === null ? "—" : `${n}%`);
const avg = (a: number[]) => (a.length ? Math.round(a.reduce((x, y) => x + y, 0) / a.length) : null);
const tones = ["sage", "amber", "blue", "red", "violet", "slate"];
const hash = (s: string) => [...s].reduce((h, c) => (h * 31 + c.charCodeAt(0)) | 0, 7);
const slug = (s: string) => s.toLowerCase().trim().replace(/[^a-z0-9]+/g, "_").replace(/^_|_$/g, "");
const randomCode = () => Array.from({ length: 6 }, () => "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[Math.floor(Math.random() * 32)]).join("");
const toneFor = (s: string) => (s === "Low adherence" || s === "Needs attention" ? "red" : ["Monitor", "Not started", "No exercises"].includes(s) ? "amber" : "green");
const issueText: Record<string, string> = { angle_below_target: "Didn't reach target", trunk_lean: "Leaned trunk", too_fast: "Too fast" };


/* ---------- Downloads (CSV, chart images) ---------- */

function downloadBlob(content: BlobPart, type: string, filename: string) {
    const url = URL.createObjectURL(new Blob([content], { type }));
    const a = document.createElement("a");
    a.href = url; a.download = filename; document.body.appendChild(a); a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
}
function toCSV(rows: (string | number | boolean | null)[][]) {
    return rows.map(r => r.map(c => { const s = c === null ? "" : String(c); return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s; }).join(",")).join("\n");
}
function svgString(id: string) {
    const el = document.getElementById(id);
    if (!el) return "";
    const clone = el.cloneNode(true) as SVGSVGElement;
    clone.setAttribute("xmlns", "http://www.w3.org/2000/svg");
    return new XMLSerializer().serializeToString(clone);
}
function exportSvg(id: string, filename: string) { downloadBlob(svgString(id), "image/svg+xml", `${filename}.svg`); }
function exportPng(id: string, filename: string) {
    const el = document.getElementById(id) as unknown as SVGSVGElement | null;
    if (!el) return;
    const vb = el.viewBox.baseVal;
    const img = new Image();
    img.onload = () => {
        const canvas = document.createElement("canvas");
        canvas.width = vb.width * 2; canvas.height = vb.height * 2;
        const ctx = canvas.getContext("2d")!;
        ctx.fillStyle = "#ffffff"; ctx.fillRect(0, 0, canvas.width, canvas.height);
        ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
        canvas.toBlob(b => b && downloadBlob(b, "image/png", `${filename}.png`));
    };
    img.src = "data:image/svg+xml;charset=utf-8," + encodeURIComponent(svgString(id));
}

/* ==================== data/converters ==================== */

/* Turn Firestore documents into typed objects. Missing fields get safe defaults,
   so a half-filled document never crashes the website. */

/** ID of the patient a sub-collection document belongs to (patients/{id}/sessions/...). */
const parentId = (d: QueryDocumentSnapshot<DocumentData>) => d.ref.parent.parent?.id || "";

function toExercise(d: QueryDocumentSnapshot<DocumentData>): Exercise {
    const v = d.data();
    const det = v.detection || {};
    return {
        id: d.id, name: str(v.name, d.id), bodyPart: str(v.bodyPart), level: str(v.level), description: str(v.description),
        cameraView: str(v.cameraView), steps: Array.isArray(v.steps) ? v.steps : [], safetyNotes: str(v.safetyNotes),
        equipment: Array.isArray(v.equipment) ? v.equipment : [], media: { videoUrl: v.media?.videoUrl ?? null, thumbnailUrl: v.media?.thumbnailUrl ?? null },
        detection: {
            side: str(det.side), countsReps: det.countsReps !== false, angles: Array.isArray(det.angles) ? det.angles : [],
            holdSeconds: numOrNull(det.holdSeconds), tempoSeconds: numOrNull(det.tempoSeconds), maxTrunkLean: numOrNull(det.maxTrunkLean),
            corrections: Array.isArray(det.corrections) ? det.corrections : [],
        },
        nextExerciseId: v.nextExerciseId ?? null, multiplayer: Boolean(v.multiplayer), pointsPerRep: num(v.pointsPerRep), active: v.active !== false,
    };
}

function toAssignment(d: QueryDocumentSnapshot<DocumentData>): Assignment {
    const v = d.data();
    return {
        id: d.id, patientId: parentId(d), exerciseId: str(v.exerciseId), exerciseName: str(v.exerciseName, str(v.exerciseId)), active: v.active !== false,
        daysPerWeek: num(v.daysPerWeek), setsPerDay: num(v.setsPerDay, 1), targetReps: num(v.targetReps), targetAngleMin: numOrNull(v.targetAngleMin), targetAngleMax: numOrNull(v.targetAngleMax),
        reminderTime: str(v.reminderTime), notes: str(v.notes), source: str(v.source, "manual"), startDate: toDate(v.startDate), endDate: toDate(v.endDate), createdAt: toDate(v.createdAt),
    };
}

/** Singapore EQ-5D-5L value set, same as the app (Luo et al. 2025, ADD20-I). Used only when a form has no saved index. */
const EQ5D_SG = { MO: [0, .065, .129, .314, .391], SC: [0, .063, .121, .274, .328], UA: [0, .070, .127, .246, .278], PD: [0, .044, .145, .479, .572], AD: [0, .086, .179, .432, .497], MOxAD: -0.007, PDxAD: -0.007 };
function eq5dIndexSG(mo: number, sc: number, ua: number, pd: number, ad: number): number | null {
    if (![mo, sc, ua, pd, ad].every(l => Number.isInteger(l) && l >= 1 && l <= 5)) return null;
    const [m, c, u, p, a] = [mo - 1, sc - 1, ua - 1, pd - 1, ad - 1];
    const loss = EQ5D_SG.MO[m] + EQ5D_SG.SC[c] + EQ5D_SG.UA[u] + EQ5D_SG.PD[p] + EQ5D_SG.AD[a] + EQ5D_SG.MOxAD * m * a + EQ5D_SG.PDxAD * p * a;
    return Math.round((1 - loss) * 1000) / 1000;
}

/** Reads the app's EQ-5D fields (pain, anxiety, filledAt) and the older names (painDiscomfort, anxietyDepression, date). */
function toEQ(d: QueryDocumentSnapshot<DocumentData>): EQ5D {
    const v = d.data();
    const lv = [num(v.mobility), num(v.selfCare), num(v.usualActivities), num(v.pain ?? v.painDiscomfort), num(v.anxiety ?? v.anxietyDepression)];
    return {
        id: d.id, patientId: parentId(d), date: toDate(v.filledAt ?? v.date), timepoint: str(v.timepoint),
        mobility: lv[0], selfCare: lv[1], usualActivities: lv[2], pain: lv[3], anxiety: lv[4], vas: num(v.vas),
        index: numOrNull(v.index) ?? eq5dIndexSG(lv[0], lv[1], lv[2], lv[3], lv[4]),
        healthState: str(v.healthState, lv.join("")), valueSet: str(v.valueSet, v.index == null ? "Singapore (calculated on website)" : ""),
    };
}

function toSuggestion(d: QueryDocumentSnapshot<DocumentData>): Suggestion {
    const v = d.data();
    return { id: d.id, patientId: parentId(d), assignmentId: str(v.assignmentId), fromExerciseId: str(v.fromExerciseId), toExerciseId: str(v.toExerciseId), accuracy: num(v.accuracy), reason: str(v.reason), status: (v.status || "pending") as Suggestion["status"], createdAt: toDate(v.createdAt) };
}

/** Accuracy saved as 0–1 or 0–100 -> 0–100. */
const toPercent = (x: unknown) => { const n = numOrNull(x); return n === null ? null : n > 0 && n <= 1 ? Math.round(n * 1000) / 10 : n; };

/** Reads a session in the app's format (exercise, reps, averageAccuracy, repAccuracies, maxAngle, targetAngle,
    score, reviewedByPhysio) and also the website's older format (exerciseId, totalReps, correctReps, accuracy…). */
function toSession(d: QueryDocumentSnapshot<DocumentData>): Session {
    const v = d.data();
    const startedAt = toDate(v.startedAt), endedAt = toDate(v.endedAt);
    const repAccuracies = Array.isArray(v.repAccuracies) ? v.repAccuracies.map(toPercent).filter((x: number | null): x is number => x !== null) : [];
    const totalReps = numOrNull(v.totalReps) ?? (typeof v.reps === "number" ? v.reps : repAccuracies.length);
    const accuracy = numOrNull(v.accuracy) ?? toPercent(v.averageAccuracy) ?? (repAccuracies.length ? Math.round(repAccuracies.reduce((a: number, b: number) => a + b, 0) / repAccuracies.length) : 0);
    const hasCorrectReps = v.correctReps !== undefined && v.correctReps !== null;
    const b = v.scoreBreakdown;
    return {
        id: d.id, patientId: parentId(d), assignmentId: str(v.assignmentId), exerciseId: str(v.exerciseId ?? v.exercise), exerciseName: str(v.exerciseName),
        startedAt, endedAt,
        durationSec: numOrNull(v.durationSec) ?? (startedAt && endedAt ? Math.max(0, Math.round((endedAt.getTime() - startedAt.getTime()) / 1000)) : 0),
        totalReps, targetReps: numOrNull(v.targetReps),
        correctReps: hasCorrectReps ? num(v.correctReps) : Math.round((totalReps * accuracy) / 100), hasCorrectReps, accuracy,
        repAccuracies, avgAngle: numOrNull(v.avgAngle), minAngle: numOrNull(v.minAngle), maxAngle: numOrNull(v.maxAngle), targetAngle: numOrNull(v.targetAngle),
        targetMin: numOrNull(v.targetMin), targetMax: numOrNull(v.targetMax), corrections: num(v.corrections),
        multiplayer: Boolean(v.multiplayer), partnerCount: num(v.partnerCount), points: num(v.points), completed: v.completed !== false,
        score: numOrNull(v.score), scoreBreakdown: b ? { form: num(b.form), reps: num(b.reps), range: num(b.range) } : null,
        reps: Array.isArray(v.reps) ? v.reps : repAccuracies.map((a: number, i: number) => ({ rep: i + 1, accuracy: a })),
        angleTimeline: { intervalMs: num(v.angleTimeline?.intervalMs, 200), values: Array.isArray(v.angleTimeline?.values) ? v.angleTimeline.values.map(Number) : [] },
        correctionLog: Array.isArray(v.correctionLog) ? v.correctionLog : [],
        reviewed: Boolean(v.reviewedByPhysio ?? v.reviewed), physioNote: str(v.physioNote), reviewedAt: toDate(v.reviewedAt),
    };
}

/* ---------- Which exercises the app can play (same rule as the app's Exercise.playable) ---------- */

/** Exercises with their own tuned rep counter in the app. Every other playable one uses the app's general checker. */
const TUNED_EXERCISES = ["shoulder_raise", "knee_angles"];
const KEYPOINT_NAMES = [
    "nose", "left_eye", "right_eye", "left_ear", "right_ear", "left_shoulder", "right_shoulder", "left_elbow", "right_elbow",
    "left_wrist", "right_wrist", "left_hip", "right_hip", "left_knee", "right_knee", "left_ankle", "right_ankle",
];
/** Can the app count reps for this exercise? */
function isPlayable(e: Exercise) {
    const r = e.detection.angles[0];
    if (!r || !e.active || !e.detection.countsReps) return false;
    return r.keypoints.length === 3 && r.keypoints.every(k => KEYPOINT_NAMES.includes(k)) &&
        r.targetMax >= r.targetMin && r.startMax >= r.startMin && (r.targetMin > r.startMax || r.targetMax < r.startMin);
}
/** Why the app can't play it (shown in the library and editor). */
function whyNotPlayable(e: Exercise) {
    const r = e.detection.angles[0];
    if (!e.active) return "Hidden from the library";
    if (!r) return "No joint angle set";
    if (!e.detection.countsReps) return "Rep counting is off";
    if (r.keypoints.length !== 3 || !r.keypoints.every(k => KEYPOINT_NAMES.includes(k))) return "Uses body points YOLO can't detect";
    if (r.targetMax < r.targetMin || r.startMax < r.startMin) return "Angle ranges are back to front";
    return "Start and target angle ranges overlap";
}

/* ==================== data/derive ==================== */

/* ONE SOURCE OF TRUTH
   Every number on the website (adherence, accuracy, streak, points, charts, alerts,
   suggestions) is calculated here from the raw sessions and assignments.
   When the app uploads a session, every page updates together. */

/** Average accuracy of a group of sessions, weighted by reps. */
const accuracyOf = (list: Session[]) => {
    if (!list.length) return null;
    const total = list.reduce((n, s) => n + s.totalReps, 0);
    if (!total) return Math.round(list.reduce((n, s) => n + s.accuracy, 0) / list.length);
    return Math.round(list.reduce((n, s) => n + s.accuracy * s.totalReps, 0) / total);
};

function buildPatient(d: QueryDocumentSnapshot<DocumentData>, assignments: Assignment[], allSessions: Session[], eq: EQ5D[]): Patient {
    const v = d.data();
    const now = Date.now();
    const name = str(v.name, d.id); // no name saved -> show the record ID
    const mine = assignments.filter(a => a.patientId === d.id && a.active);
    const sessions = allSessions.filter(s => s.patientId === d.id); // already newest first
    const last7 = sessions.filter(s => s.startedAt && now - s.startedAt.getTime() < 7 * DAY);
    const expected7 = mine.reduce((n, a) => n + a.daysPerWeek * Math.max(1, a.setsPerDay), 0);
    const lastDate = sessions[0]?.startedAt ?? toDate(v.lastActive);
    const hasData = sessions.length > 0;
    const adherence = hasData && expected7 ? Math.min(100, Math.round((last7.length / expected7) * 100)) : null;
    const accuracy = accuracyOf(last7);

    // streak = consecutive days with a session, counting back from today (or yesterday)
    const days = new Set(sessions.filter(s => s.startedAt).map(s => dayKey(s.startedAt!)));
    let streak = 0;
    let cursor = startOfDay(new Date());
    if (!days.has(dayKey(cursor))) cursor = new Date(cursor.getTime() - DAY);
    while (days.has(dayKey(cursor))) { streak++; cursor = new Date(cursor.getTime() - DAY); }

    const daysInactive = lastDate ? Math.floor((startOfDay(new Date()).getTime() - startOfDay(lastDate).getTime()) / DAY) : null;
    let status = "Active";
    if (!mine.length) status = "No exercises";
    else if (!hasData) status = "Not started";
    else if ((daysInactive !== null && daysInactive >= 5) || (adherence !== null && adherence < 40)) status = "Low adherence";
    else if (accuracy !== null && accuracy < 65) status = "Needs attention";
    else if (accuracy !== null && accuracy >= 80 && (adherence ?? 0) >= 70) status = "On track";

    const myEq = eq.filter(x => x.patientId === d.id).sort((a, b) => (a.date?.getTime() ?? 0) - (b.date?.getTime() ?? 0));
    return {
        id: d.id, name, call: name.split(" ")[0], age: num(v.age), gender: str(v.gender), program: str(v.condition), physioId: str(v.physioId),
        linkCode: str(v.linkCode), linked: Boolean(v.uid || v.accountUid), createdAt: toDate(v.createdAt),
        assignments: mine, exercise: mine.map(a => a.exerciseName).join(", ") || "No exercise assigned",
        sessions, unreviewed: sessions.filter(s => !s.reviewed).length,
        adherence, accuracy, lastDate, last: fmtRelative(lastDate), status,
        sessionsCompleted: sessions.length, points: sessions.reduce((n, s) => n + s.points, 0), badges: numOrNull(v.badges ?? v.stats?.badges), streak,
        eqBaseline: myEq.find(e => e.timepoint === "baseline") || myEq[0] || null, eqLatest: myEq.length > 1 ? myEq[myEq.length - 1] : null,
        initials: name.split(" ").filter(Boolean).slice(0, 2).map(w => w[0]).join("").toUpperCase() || "?",
        tone: tones[Math.abs(hash(d.id)) % tones.length], raw: v,
    };
}

/** Accuracy and session count per day for the last `days` days (null = no sessions that day). */
function dailySeries(sessions: Session[], days = 14) {
    const today = startOfDay(new Date()).getTime();
    return Array.from({ length: days }, (_, i) => {
        const d = new Date(today - (days - 1 - i) * DAY);
        const rows = sessions.filter(s => s.startedAt && dayKey(s.startedAt) === dayKey(d));
        return { label: fmtShort(d), accuracy: accuracyOf(rows), sessions: rows.length };
    });
}

/** One row per patient per day (used for the daily CSV export). */
function dailyRows(sessions: Session[]) {
    const map = new Map<string, { patientId: string; date: string; sessions: number; totalReps: number; correctReps: number; minutes: number; points: number }>();
    for (const s of sessions) {
        if (!s.startedAt) continue;
        const key = `${s.patientId}|${dayKey(s.startedAt)}`;
        const r = map.get(key) || { patientId: s.patientId, date: dayKey(s.startedAt), sessions: 0, totalReps: 0, correctReps: 0, minutes: 0, points: 0 };
        r.sessions++; r.totalReps += s.totalReps; r.correctReps += s.correctReps; r.minutes += s.durationSec / 60; r.points += s.points;
        map.set(key, r);
    }
    return [...map.values()].sort((a, b) => (a.date < b.date ? -1 : 1)).map(r => ({ ...r, accuracy: r.totalReps ? Math.round((r.correctReps / r.totalReps) * 100) : null, minutes: Math.round(r.minutes * 10) / 10 }));
}

/* ==================== data/actions ==================== */

/* EVERY WRITE the website makes to Firestore lives in this file.
   Pages never write to the database directly, so the structure stays consistent. */

async function addPatient(f: { name: string; age: string; gender: string; condition: string }) {
    const ref = doc(collection(db, "patients"));
    const code = randomCode();
    const b = writeBatch(db);
    b.set(ref, {
        name: f.name.trim(), age: Number(f.age) || null, gender: f.gender, condition: f.condition.trim(), physioId: PHYSIO_ID,
        createdAt: serverTimestamp(), uid: null, linkCode: code, lastActive: null, fcmToken: null,
    });
    b.set(doc(db, "linkCodes", code), { patientId: ref.id, physioId: PHYSIO_ID });
    await b.commit();
    return { id: ref.id, code };
}

/** Deletes the patient and everything under them. Asks for confirmation first. */
async function deletePatientEverywhere(p: Patient) {
    if (!window.confirm(`Delete ${p.name} and all their data (sessions, assignments, messages…)? This cannot be undone.`)) return false;
    for (const sub of ["assignments", "sessions", "dailySummary", "eq5d", "messages", "suggestions"]) {
        const snap = await getDocs(collection(db, "patients", p.id, sub));
        for (let i = 0; i < snap.docs.length; i += 400) {
            const b = writeBatch(db);
            snap.docs.slice(i, i + 400).forEach(x => b.delete(x.ref));
            await b.commit();
        }
    }
    if (p.linkCode) await deleteDoc(doc(db, "linkCodes", p.linkCode)).catch(() => undefined);
    await deleteDoc(doc(db, "patients", p.id));
    return true;
}

type AssignmentInput = {
    daysPerWeek: number; setsPerDay: number; targetReps: number; targetAngleMin: number | null; targetAngleMax: number | null;
    reminderTime: string; notes: string; startDate: Date; endDate: Date | null; source: string;
};

/** Adds an exercise to the patient's app. replaceIds = assignments to stop at the same time. */
async function createAssignment(patientId: string, ex: Exercise, f: AssignmentInput, replaceIds: string[]) {
    const col = collection(db, "patients", patientId, "assignments");
    const data = {
        exerciseId: ex.id, exerciseName: ex.name, assignedBy: PHYSIO_ID, active: true,
        daysPerWeek: f.daysPerWeek, setsPerDay: f.setsPerDay, targetReps: f.targetReps,
        targetAngleMin: f.targetAngleMin, targetAngleMax: f.targetAngleMax, reminderTime: f.reminderTime, notes: f.notes, source: f.source,
        startDate: Timestamp.fromDate(f.startDate), endDate: f.endDate ? Timestamp.fromDate(f.endDate) : null,
    };
    // Same rule as the app team: if this exercise is already active for the patient, update it instead of adding a second one
    const existing = await getDocs(query(col, where("exerciseId", "==", ex.id), where("active", "==", true)));
    const b = writeBatch(db);
    const keep = existing.empty ? null : existing.docs[0].ref;
    if (keep) b.update(keep, { ...data, updatedAt: serverTimestamp() });
    else b.set(doc(col), { ...data, createdAt: serverTimestamp() });
    replaceIds.filter(id => id !== keep?.id).forEach(id => b.update(doc(db, "patients", patientId, "assignments", id), { active: false, updatedAt: serverTimestamp() }));
    await b.commit();
    return keep ? "updated" as const : "created" as const;
}

const stopAssignment = (patientId: string, assignmentId: string) =>
    updateDoc(doc(db, "patients", patientId, "assignments", assignmentId), { active: false });

async function createSuggestion(patientId: string, s: Omit<Suggestion, "id" | "patientId" | "status" | "createdAt">) {
    await addDoc(collection(db, "patients", patientId, "suggestions"), { ...s, status: "pending", createdAt: serverTimestamp(), decidedAt: null });
}

/** Approve (creates the new assignment and stops the old one), reject, or undo a suggestion. */
async function decideSuggestion(s: Suggestion, status: Suggestion["status"], exercises: Exercise[], assignments: Assignment[]) {
    if (status === "approved") {
        const ex = exercises.find(e => e.id === s.toExerciseId);
        const old = assignments.find(a => a.id === s.assignmentId && a.patientId === s.patientId);
        if (!ex) throw new Error("The suggested exercise is no longer in the library.");
        if (!old) throw new Error("The patient's current assignment no longer exists. Use 'Edit first' to set reps and days.");
        await createAssignment(s.patientId, ex, {
            daysPerWeek: old.daysPerWeek, setsPerDay: old.setsPerDay, targetReps: old.targetReps,
            targetAngleMin: null, targetAngleMax: null, reminderTime: old.reminderTime, notes: "",
            startDate: new Date(), endDate: old.endDate, source: "ai",
        }, [old.id]);
    }
    await updateDoc(doc(db, "patients", s.patientId, "suggestions", s.id), { status, decidedAt: status === "pending" ? null : serverTimestamp() });
}

/** Creates or updates an exercise in the library. */
async function saveExercise(id: string, data: Record<string, unknown>, isNew: boolean) {
    await setDoc(doc(db, "exercises", id), { ...data, createdBy: PHYSIO_ID, updatedAt: serverTimestamp(), ...(isNew ? { createdAt: serverTimestamp() } : {}) }, { merge: true });
}

const reviewSession = (patientId: string, sessionId: string, note: string, reviewed: boolean) =>
    updateDoc(doc(db, "patients", patientId, "sessions", sessionId), { physioNote: note, reviewedByPhysio: reviewed, reviewed, reviewedAt: reviewed ? serverTimestamp() : null });

const sendMessage = (patientId: string, text: string) =>
    addDoc(collection(db, "patients", patientId, "messages"), { from: "physio", text: text.trim(), createdAt: serverTimestamp(), read: false });

/* ==================== data/store ==================== */

/* THE LIVE DATA STORE
   Opens one live connection per collection when the website starts and shares the
   results with every page. Pages read from here with useStore() and never open their
   own connections, so the whole website always shows the same, up-to-date data. */

type Store = {
    patients: Patient[]; exercises: Exercise[]; assignments: Assignment[]; sessions: Session[];
    suggestions: Suggestion[]; eq: EQ5D[]; dbState: DbState; dbError: string;
    physio: { name: string; clinic: string; email: string } | null; // physios/{PHYSIO_ID}
    exerciseName: (id: string, fallback?: string) => string;
};

const StoreCtx = createContext<Store | null>(null);

function useStore() {
    const s = useContext(StoreCtx);
    if (!s) throw new Error("useStore must be used inside <DataProvider>");
    return s;
}

function DataProvider({ children }: { children: ReactNode }) {
    const [dbState, setDbState] = useState<DbState>("loading");
    const [dbError, setDbError] = useState("");
    const [patientDocs, setPatientDocs] = useState<QueryDocumentSnapshot<DocumentData>[]>([]);
    const [exercises, setExercises] = useState<Exercise[]>([]);
    const [rawAssignments, setAssignments] = useState<Assignment[]>([]);
    const [rawSessions, setSessions] = useState<Session[]>([]);
    const [eq, setEq] = useState<EQ5D[]>([]);
    const [suggestions, setSuggestions] = useState<Suggestion[]>([]);
    const [physio, setPhysio] = useState<Store["physio"]>(null);

    // Live listeners: one per collection, for all patients at once
    useEffect(() => {
        const fail = (e: Error) => { setDbState("error"); setDbError(e.message); console.error("[Firebase]", e); };
        const unsubs = [
            onSnapshot(collection(db, "patients"), s => { setPatientDocs(s.docs); setDbState("live"); }, fail),
            onSnapshot(doc(db, "physios", PHYSIO_ID), d => setPhysio(d.exists() ? { name: str(d.data().name), clinic: str(d.data().clinic), email: str(d.data().email) } : null), fail),
            onSnapshot(collection(db, "exercises"), s => setExercises(s.docs.map(toExercise).sort((a, b) => a.name.localeCompare(b.name))), fail),
            onSnapshot(collectionGroup(db, "assignments"), s => setAssignments(s.docs.map(toAssignment)), fail),
            onSnapshot(collectionGroup(db, "sessions"), s => setSessions(s.docs.map(toSession)), fail),
            onSnapshot(collectionGroup(db, "eq5d"), s => setEq(s.docs.map(toEQ)), fail),
            onSnapshot(collectionGroup(db, "suggestions"), s => setSuggestions(s.docs.map(toSuggestion)), fail),
        ];
        return () => unsubs.forEach(u => u());
    }, []);

    // Exercise names always come from the library, so renaming an exercise updates everywhere
    const exerciseName = useMemo(() => {
        const names = new Map(exercises.map(e => [e.id, e.name]));
        return (id: string, fallback = "") => names.get(id) || fallback || id.replace(/_/g, " ").replace(/^./, c => c.toUpperCase());
    }, [exercises]);
    const assignments = useMemo(() => rawAssignments.map(a => ({ ...a, exerciseName: exerciseName(a.exerciseId, a.exerciseName) })), [rawAssignments, exerciseName]);
    const sessions = useMemo(() => rawSessions
        .map(s => ({ ...s, exerciseName: exerciseName(s.exerciseId, s.exerciseName) }))
        .sort((a, b) => (b.startedAt?.getTime() ?? 0) - (a.startedAt?.getTime() ?? 0)), [rawSessions, exerciseName]);

    // Patients with all their numbers calculated from sessions
    const patients = useMemo(() => patientDocs.map(d => buildPatient(d, assignments, sessions, eq)).sort((a, b) => a.name.localeCompare(b.name)), [patientDocs, assignments, sessions, eq]);

    // AI suggestions: an assignment done well (accuracy >= threshold over recent sessions) whose exercise has a supported next step
    const suggested = useRef(new Set<string>());
    useEffect(() => {
        if (dbState !== "live") return;
        const now = Date.now();
        for (const a of assignments) {
            if (!a.active || suggested.current.has(a.id) || suggestions.some(s => s.assignmentId === a.id && s.patientId === a.patientId)) continue;
            const recent = sessions.filter(s => s.patientId === a.patientId && (s.assignmentId ? s.assignmentId === a.id : s.exerciseId === a.exerciseId) && s.startedAt && now - s.startedAt.getTime() < 14 * DAY);
            const acc = accuracyOf(recent);
            if (recent.length < AI_MIN_SESSIONS || acc === null || acc < AI_THRESHOLD) continue;
            const next = exercises.find(e => e.id === exercises.find(x => x.id === a.exerciseId)?.nextExerciseId);
            if (!next || !isPlayable(next)) continue;
            suggested.current.add(a.id);
            createSuggestion(a.patientId, {
                assignmentId: a.id, fromExerciseId: a.exerciseId, toExerciseId: next.id, accuracy: acc,
                reason: `Accuracy ${acc}% over the last ${recent.length} sessions of ${a.exerciseName}.`,
            }).catch(e => console.error("[Suggestions]", e));
        }
    }, [assignments, sessions, exercises, suggestions, dbState]);

    const value: Store = { patients, exercises, assignments, sessions, suggestions, eq, dbState, dbError, exerciseName, physio };
    return <StoreCtx.Provider value={value}>{children}</StoreCtx.Provider>;
}

/* ==================== nav ==================== */

/* Which page is open, and which patient / session / exercise it is showing.
   Any page can call useNav() to move to another page. */

type Nav = {
    view: View; go: (v: View) => void;
    selectedId: string; sessionId: string; exerciseId: string;
    rxPatient: string; rxExercise: string; setRxPatient: (id: string) => void; setRxExercise: (id: string) => void;
    openPatient: (id: string) => void; openSession: (id: string) => void;
    openExercise: (id: string) => void; editExercise: (id: string) => void;
    assign: (patientId: string, exerciseId: string) => void;
};

const NavCtx = createContext<Nav | null>(null);

function useNav() {
    const n = useContext(NavCtx);
    if (!n) throw new Error("useNav must be used inside <NavProvider>");
    return n;
}

function NavProvider({ children }: { children: ReactNode }) {
    const [view, setView] = useState<View>("overview");
    const [selectedId, setSelectedId] = useState("");
    const [sessionId, setSessionId] = useState("");
    const [exerciseId, setExerciseId] = useState("");
    const [rxPatient, setRxPatient] = useState("");
    const [rxExercise, setRxExercise] = useState("");
    const go = (v: View) => { setView(v); window.scrollTo(0, 0); };
    const value: Nav = {
        view, go, selectedId, sessionId, exerciseId, rxPatient, rxExercise, setRxPatient, setRxExercise,
        openPatient: id => { setSelectedId(id); go("patient"); },
        openSession: id => { setSessionId(id); go("session"); },
        openExercise: id => { setExerciseId(id); go("exerciseView"); },
        editExercise: id => { setExerciseId(id); go("exercise"); },
        assign: (pid, eid) => { setRxPatient(pid); setRxExercise(eid); go("prescriptions"); },
    };
    return <NavCtx.Provider value={value}>{children}</NavCtx.Provider>;
}

/* ==================== ui/Icon ==================== */

type IconName =
    | "grid"
    | "users"
    | "chart"
    | "activity"
    | "clipboard"
    | "message"
    | "bell"
    | "settings"
    | "search"
    | "chevron"
    | "calendar"
    | "clock"
    | "more"
    | "arrow"
    | "check"
    | "warning"
    | "play"
    | "plus"
    | "filter"
    | "logout"
    | "shield"
    | "spark"
    | "download"
    | "flask"
    | "x"
    | "edit"
    | "trophy"
    | "sync"
    | "trash";

const iconPaths: Record<IconName, ReactNode> = {
    grid: <><rect x="3" y="3" width="7" height="7" rx="2" /><rect x="14" y="3" width="7" height="7" rx="2" /><rect x="3" y="14" width="7" height="7" rx="2" /><rect x="14" y="14" width="7" height="7" rx="2" /></>,
    users: <><path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2" /><circle cx="9" cy="7" r="4" /><path d="M22 21v-2a4 4 0 0 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75" /></>,
    chart: <><path d="M3 3v18h18" /><path d="m7 16 4-5 4 3 5-7" /></>,
    activity: <><path d="M3 12h4l3-8 4 16 3-8h4" /></>,
    clipboard: <><rect x="5" y="4" width="14" height="17" rx="2" /><path d="M9 4V2h6v2M9 9h6M9 13h6M9 17h4" /></>,
    message: <><path d="M21 15a4 4 0 0 1-4 4H8l-5 3V7a4 4 0 0 1 4-4h10a4 4 0 0 1 4 4z" /><path d="M8 9h8M8 13h5" /></>,
    bell: <><path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M10 21h4" /></>,
    settings: <><circle cx="12" cy="12" r="3" /><path d="M19.4 15a2 2 0 0 0 .4 2.2l.1.1-2.6 2.6-.1-.1a2 2 0 0 0-2.2-.4 2 2 0 0 0-1.2 1.8V21h-3.6v-.2A2 2 0 0 0 9 19a2 2 0 0 0-2.2.4l-.1.1-2.6-2.6.1-.1A2 2 0 0 0 4.6 15a2 2 0 0 0-1.8-1.2H3v-3.6h.2A2 2 0 0 0 5 9a2 2 0 0 0-.4-2.2l-.1-.1 2.6-2.6.1.1A2 2 0 0 0 9 4.6a2 2 0 0 0 1.2-1.8V3h3.6v.2A2 2 0 0 0 15 5a2 2 0 0 0 2.2-.4l.1-.1 2.6 2.6-.1.1A2 2 0 0 0 19.4 9a2 2 0 0 0 1.8 1.2h.2v3.6h-.2A2 2 0 0 0 19.4 15z" /></>,
    search: <><circle cx="11" cy="11" r="7" /><path d="m20 20-4-4" /></>,
    chevron: <path d="m9 18 6-6-6-6" />,
    calendar: <><rect x="3" y="5" width="18" height="16" rx="2" /><path d="M16 3v4M8 3v4M3 10h18" /></>,
    clock: <><circle cx="12" cy="12" r="9" /><path d="M12 7v5l3 2" /></>,
    more: <><circle cx="5" cy="12" r="1" fill="currentColor" stroke="none" /><circle cx="12" cy="12" r="1" fill="currentColor" stroke="none" /><circle cx="19" cy="12" r="1" fill="currentColor" stroke="none" /></>,
    arrow: <><path d="M5 12h14M13 6l6 6-6 6" /></>,
    check: <path d="m5 12 4 4L19 6" />,
    warning: <><path d="M10.3 3.6 2.4 18a2 2 0 0 0 1.8 3h15.6a2 2 0 0 0 1.8-3L13.7 3.6a2 2 0 0 0-3.4 0z" /><path d="M12 9v4M12 17h.01" /></>,
    play: <path d="m8 5 11 7-11 7z" />,
    plus: <path d="M12 5v14M5 12h14" />,
    filter: <path d="M4 6h16M7 12h10M10 18h4" />,
    logout: <><path d="M10 17l5-5-5-5M15 12H3M21 19V5a2 2 0 0 0-2-2h-6" /></>,
    shield: <><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z" /><path d="m9 12 2 2 4-4" /></>,
    spark: <><path d="m12 3 1.4 4.1L17.5 8.5l-4.1 1.4L12 14l-1.4-4.1-4.1-1.4 4.1-1.4zM18.5 15l.7 2.3 2.3.7-2.3.7-.7 2.3-.7-2.3-2.3-.7 2.3-.7z" /></>,
    download: <><path d="M12 3v12M7 10l5 5 5-5M4 21h16" /></>,
    flask: <><path d="M9 3h6M10 3v6L4.5 18.5A2 2 0 0 0 6.2 21.5h11.6a2 2 0 0 0 1.7-3L14 9V3" /><path d="M7 15h10" /></>,
    x: <path d="M18 6 6 18M6 6l12 12" />,
    edit: <><path d="M12 20h9" /><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4z" /></>,
    trophy: <><path d="M8 21h8M12 17v4M7 4h10v5a5 5 0 0 1-10 0z" /><path d="M17 5h3v2a3 3 0 0 1-3 3M7 5H4v2a3 3 0 0 0 3 3" /></>,
    trash: <><path d="M3 6h18M8 6V4h8v2M6 6l1 15h10l1-15M10 11v6M14 11v6" /></>,
    sync: <><path d="M21 12a9 9 0 0 1-15.5 6.2L3 16M3 12a9 9 0 0 1 15.5-6.2L21 8" /><path d="M21 3v5h-5M3 21v-5h5" /></>,
};

function Icon({ name, size = 18, className = "" }: { name: IconName; size?: number; className?: string }) {
    return <svg className={className} width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{iconPaths[name]}</svg>;
}

/* ==================== ui/components ==================== */

/* Shared building blocks used by every page. */

function Logo({ dark = false }: { dark?: boolean }) {
    return <div className="flex items-center gap-3"><div className="logo-mark"><span /><span /></div><div><div className={`text-[17px] font-bold tracking-[-.025em] ${dark ? "text-white" : "text-[#172b35]"}`}>MoveKaki</div><div className="text-[9px] font-semibold uppercase tracking-[.18em] text-slate-400">Physio Portal</div></div></div>;
}

function StatCard({ label, value, detail, icon, tone = "teal" }: { label: string; value: string; detail: string; icon: IconName; tone?: string }) {
    return <div className="card p-5 min-w-0"><div className={`stat-icon ${tone}`}><Icon name={icon} size={19} /></div><p className="mt-5 text-[12px] font-medium text-slate-500">{label}</p><div className="mt-1 flex items-end gap-2 flex-wrap"><p className="text-[27px] font-semibold tracking-[-.04em] text-[#18313a]">{value}</p><p className="mb-1 text-[10px] font-semibold text-slate-400">{detail}</p></div></div>;
}

function Status({ text, tone = "green" }: { text: string; tone?: string }) { return <span className={`status status-${tone}`}><i />{text}</span>; }

function Page({ children }: { children: ReactNode }) { return <main className="p-5 md:p-8 max-w-[1560px] mx-auto">{children}</main>; }

function PageIntro({ title, sub, action }: { title: string; sub: string; action?: ReactNode }) { return <div className="mb-7 flex flex-col sm:flex-row sm:items-start justify-between gap-4"><div><h2 className="text-[24px] md:text-[27px] font-semibold tracking-[-.035em] text-[#18313a]">{title}</h2><p className="mt-1 text-sm text-slate-500">{sub}</p></div>{action}</div>; }

function Empty({ text }: { text: string }) { return <p className="p-6 text-center text-xs text-slate-400">{text}</p>; }

function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
    return <div className="fixed inset-0 z-50 grid place-items-center bg-slate-950/40 p-4" onClick={onClose}><div className="card w-full max-w-lg p-6 max-h-[90vh] overflow-auto" onClick={e => e.stopPropagation()}><div className="flex justify-between items-center mb-5"><h2 className="section-title">{title}</h2><button type="button" onClick={onClose} className="text-slate-400"><Icon name="x" /></button></div>{children}</div></div>;
}

function ExportButtons({ id, name }: { id: string; name: string }) {
    return <div className="flex gap-2"><button onClick={() => exportPng(id, name)} className="secondary-btn !py-2"><Icon name="download" size={14} /> PNG</button><button onClick={() => exportSvg(id, name)} className="secondary-btn !py-2"><Icon name="download" size={14} /> SVG</button></div>;
}

/* ---------- Charts (drawn as SVG so they can be exported as PNG/SVG) ---------- */

/** Line chart, 0–100 scale; null values are skipped. */
function LineChart({ id, values, labels, color = "#3f827b", emptyText = "No sessions in this period" }: { id: string; values: (number | null)[]; labels: string[]; color?: string; emptyText?: string }) {
    const W = 640, H = 230, L = 36, R = 14, T = 12, B = 26;
    const x = (i: number) => L + (i * (W - L - R)) / Math.max(1, labels.length - 1);
    const y = (v: number) => T + ((100 - v) * (H - T - B)) / 100;
    const pts = values.map((v, i) => (v === null ? null : [x(i), y(v), v, i] as const)).filter(Boolean) as (readonly [number, number, number, number])[];
    return <svg id={id} viewBox={`0 0 ${W} ${H}`} className="w-full h-auto" fontFamily="DM Sans, Arial, sans-serif">
        <rect width={W} height={H} fill="#ffffff" />
        {[0, 25, 50, 75, 100].map(v => <g key={v}><line x1={L} x2={W - R} y1={y(v)} y2={y(v)} stroke="#e2e8f0" strokeDasharray="4 4" /><text x={L - 8} y={y(v) + 3} fontSize="10" fill="#94a3b8" textAnchor="end">{v}</text></g>)}
        {labels.map((l, i) => (labels.length <= 8 || i % 2 === 0) && <text key={i} x={x(i)} y={H - 6} fontSize="10" fill="#94a3b8" textAnchor="middle">{l}</text>)}
        {pts.length > 1 && <polyline fill="none" stroke={color} strokeWidth="2.5" strokeLinejoin="round" points={pts.map(p => `${p[0]},${p[1]}`).join(" ")} />}
        {pts.map(p => <circle key={p[3]} cx={p[0]} cy={p[1]} r="3.5" fill="#fff" stroke={color} strokeWidth="2.5"><title>{`${labels[p[3]]}: ${p[2]}%`}</title></circle>)}
        {!pts.length && <text x={W / 2} y={H / 2} fontSize="12" fill="#94a3b8" textAnchor="middle">{emptyText}</text>}
    </svg>;
}

/** Joint angle over a session, with the target range shaded. */
function AngleChart({ id, s }: { id: string; s: Session }) {
    const W = 900, H = 280, L = 40, R = 14, T = 14, B = 28;
    const vals = s.angleTimeline.values;
    const lo = Math.max(0, Math.floor(Math.min(...vals, s.targetMin ?? 180) / 10) * 10 - 10);
    const hi = Math.min(200, Math.ceil(Math.max(...vals, s.targetMax ?? 0) / 10) * 10 + 10);
    const x = (i: number) => L + (i * (W - L - R)) / Math.max(1, vals.length - 1);
    const y = (v: number) => T + ((hi - v) * (H - T - B)) / Math.max(1, hi - lo);
    const totalSec = (vals.length * s.angleTimeline.intervalMs) / 1000;
    const ticks = Array.from({ length: 6 }, (_, i) => Math.round((totalSec * i) / 5));
    const gridVals = Array.from({ length: 5 }, (_, i) => Math.round(lo + ((hi - lo) * i) / 4));
    return <svg id={id} viewBox={`0 0 ${W} ${H}`} className="w-full h-auto" fontFamily="DM Sans, Arial, sans-serif">
        <rect width={W} height={H} fill="#ffffff" />
        {s.targetMin !== null && s.targetMax !== null && <><rect x={L} y={y(s.targetMax)} width={W - L - R} height={Math.max(0, y(s.targetMin) - y(s.targetMax))} fill="#e3f1ed" /><text x={W - R - 4} y={y(s.targetMax) + 12} fontSize="10" fill="#3f827b" textAnchor="end">Target {s.targetMin}–{s.targetMax}°</text></>}
        {gridVals.map(v => <g key={v}><line x1={L} x2={W - R} y1={y(v)} y2={y(v)} stroke="#e2e8f0" strokeDasharray="4 4" /><text x={L - 8} y={y(v) + 3} fontSize="10" fill="#94a3b8" textAnchor="end">{v}°</text></g>)}
        {ticks.map((t, i) => <text key={i} x={L + (i * (W - L - R)) / 5} y={H - 8} fontSize="10" fill="#94a3b8" textAnchor="middle">{t}s</text>)}
        {vals.length > 1 ? <polyline fill="none" stroke="#2f6f68" strokeWidth="2" strokeLinejoin="round" points={vals.map((v, i) => `${x(i)},${y(v)}`).join(" ")} /> : <text x={W / 2} y={H / 2} fontSize="12" fill="#94a3b8" textAnchor="middle">No angle data saved for this session</text>}
        {s.correctionLog.map((c, i) => { const cx = L + (c.atSec / Math.max(1, totalSec)) * (W - L - R); return <g key={i}><line x1={cx} x2={cx} y1={T} y2={H - B} stroke="#d36959" strokeDasharray="3 3" /><circle cx={cx} cy={T + 4} r="4" fill="#d36959"><title>{`${c.atSec}s: ${c.message}`}</title></circle></g>; })}
    </svg>;
}

const eqDims: [keyof EQ5D, string][] = [["mobility", "Mobility"], ["selfCare", "Self-care"], ["usualActivities", "Usual activities"], ["pain", "Pain / discomfort"], ["anxiety", "Anxiety / depression"]];

function EQ5DChart({ id, list }: { id: string; list: Patient[] }) {
    const W = 640, H = 250, L = 36, R = 12, T = 34, B = 34;
    const mean = (k: keyof EQ5D, w: "eqBaseline" | "eqLatest") => list.reduce((a, p) => a + Number(p[w]![k]), 0) / Math.max(1, list.length);
    const gw = (W - L - R) / eqDims.length, bw = 26;
    const y = (v: number) => T + ((5 - v) * (H - T - B)) / 4;
    return <svg id={id} viewBox={`0 0 ${W} ${H}`} className="w-full h-auto" fontFamily="DM Sans, Arial, sans-serif">
        <rect width={W} height={H} fill="#ffffff" />
        <text x={L} y={18} fontSize="13" fontWeight="600" fill="#233a43">EQ-5D average level (1 = no problems, 5 = extreme)</text>
        {[1, 2, 3, 4, 5].map(v => <g key={v}><line x1={L} x2={W - R} y1={y(v)} y2={y(v)} stroke="#e2e8f0" strokeDasharray="4 4" /><text x={L - 8} y={y(v) + 3} fontSize="10" fill="#94a3b8" textAnchor="end">{v}</text></g>)}
        {list.length ? eqDims.map(([k, label], i) => { const cx = L + gw * i + gw / 2; const b = mean(k, "eqBaseline"), l = mean(k, "eqLatest"); return <g key={label}><rect x={cx - bw - 2} y={y(b)} width={bw} height={Math.max(0, y(1) - y(b))} rx="4" fill="#cbd5d3" /><rect x={cx + 2} y={y(l)} width={bw} height={Math.max(0, y(1) - y(l))} rx="4" fill="#3f827b" /><text x={cx} y={H - 12} fontSize="10" fill="#64748b" textAnchor="middle">{label}</text></g>; }) : <text x={W / 2} y={H / 2} fontSize="12" fill="#94a3b8" textAnchor="middle">Needs patients with both a baseline and a follow-up EQ-5D</text>}
    </svg>;
}

/* ==================== ui/ExerciseDemo ==================== */

/* Animated exercise demo, drawn from the exercise's own angle rules (the same rules the app checks). */

type Pt = [number, number];
const rad = (d: number) => (d * Math.PI) / 180;
const along = (p: Pt, deg: number, len: number): Pt => [p[0] + len * Math.cos(rad(deg)), p[1] + len * Math.sin(rad(deg))];

/** Which body part moves, and how the measured angle maps to a screen direction (side view, facing right). */
function demoKind(ex: Exercise) {
    const r = ex.detection.angles[0];
    const n = (r?.name || ex.bodyPart || "").toLowerCase();
    if (n.includes("knee")) return (r && r.startMin >= 140) ? "kneeStanding" : "kneeSeated";
    if (n.includes("hip")) return "hip";
    if (n.includes("elbow")) return "elbow";
    return "shoulder";
}

function figureAt(kind: string, a: number) {
    // body segments, the 3 measured points, and how to draw the target zone (wedge) around the moving joint
    const seg: [Pt, Pt][] = [];
    const faded: [Pt, Pt][] = [];
    let head: Pt, joint: Pt, measured: Pt[], dir: (deg: number) => number, wr: number, label: Pt;
    // standing body (side view, facing right)
    const S: Pt = [190, 152], H: Pt = [190, 242];
    const legs = () => { seg.push([H, [194, 292]], [[194, 292], [196, 342]]); faded.push([H, [184, 292]], [[184, 292], [182, 342]]); };
    if (kind === "kneeSeated") {
        const Hs: Pt = [170, 205], Ss: Pt = [168, 115], K: Pt = [248, 205];
        dir = d => 180 - d; wr = 92;
        const A = along(K, dir(a), 72);
        head = [162, 88]; joint = K; measured = [Hs, K, A]; label = [K[0] + 10, K[1] - 22];
        seg.push([Ss, Hs], [Hs, K], [K, A]);
        faded.push([K, along(K, 90, 72)], [Ss, [196, 165]], [[196, 165], [232, 195]]);
    } else if (kind === "kneeStanding") {
        const K: Pt = [205, 280];
        const Hk = along(K, -90 - (180 - a) / 2, 62), A = along(K, 90 + (180 - a) / 2, 62), Sk = along(Hk, -95, 90);
        dir = () => 0; wr = 0;
        head = [Sk[0] - 4, Sk[1] - 30]; joint = K; measured = [Hk, K, A]; label = [K[0] + 16, K[1] + 4];
        seg.push([Sk, Hk], [Hk, K], [K, A], [Sk, along(Sk, 25, 55)]);
    } else if (kind === "hip") {
        dir = d => -90 + d; wr = 118;
        const K = along(H, dir(a), 52), A = along(K, dir(a), 50);
        head = [184, 122]; joint = H; measured = [S, H, K]; label = [H[0] - 62, H[1] + 4];
        seg.push([S, H], [H, K], [K, A], [S, [196, 228]]);
        faded.push([H, [186, 292]], [[186, 292], [186, 342]]);
    } else if (kind === "elbow") {
        const E: Pt = [192, 205];
        dir = d => -90 + d; wr = 66;
        const W = along(E, dir(a), 50);
        head = [184, 122]; joint = E; measured = [S, E, W]; label = [E[0] - 60, E[1] + 4];
        seg.push([S, H], [S, E], [E, W]);
        legs();
    } else {
        dir = d => 90 - d; wr = 118;
        const E = along(S, dir(a), 56), W = along(E, dir(a), 50);
        head = [180, 124]; joint = S; measured = [H, S, E]; label = [S[0] - 70, S[1] + 26];
        seg.push([S, H], [S, E], [E, W]);
        faded.push([S, [186, 224]]);
        legs();
    }
    return { seg, faded, head, joint, measured, dir, wr, label };
}

function useDemoAngle(ex: Exercise) {
    const r = ex.detection.angles[0];
    const start = r ? (r.startMin + r.startMax) / 2 : 90;
    const target = r ? (r.targetMin + r.targetMax) / 2 : 90;
    const [state, setState] = useState({ angle: start, phase: "rest" as "rest" | "move" | "hold" | "return" });
    useEffect(() => {
        if (!r) return;
        const move = Math.max(0.9, (ex.detection.tempoSeconds ?? 3) / 2) * 1000;
        const hold = Math.max(0.4, ex.detection.holdSeconds ?? 0.4) * 1000, rest = 900;
        const cycle = rest + move + hold + move;
        const ease = (x: number) => 0.5 - Math.cos(Math.PI * x) / 2;
        const t0 = performance.now();
        let raf = 0;
        const tick = (now: number) => {
            const t = (now - t0) % cycle;
            if (t < rest) setState({ angle: start, phase: "rest" });
            else if (t < rest + move) setState({ angle: start + (target - start) * ease((t - rest) / move), phase: "move" });
            else if (t < rest + move + hold) setState({ angle: target, phase: "hold" });
            else setState({ angle: target + (start - target) * ease((t - rest - move - hold) / move), phase: "return" });
            raf = requestAnimationFrame(tick);
        };
        raf = requestAnimationFrame(tick);
        return () => cancelAnimationFrame(raf);
    }, [ex.id, start, target, ex.detection.tempoSeconds, ex.detection.holdSeconds, r]);
    return state;
}

function DemoSvg({ ex, angle, small = false }: { ex: Exercise; angle: number; small?: boolean }) {
    const r = ex.detection.angles[0];
    const kind = demoKind(ex);
    const f = figureAt(kind, angle);
    const inTarget = r ? angle >= r.targetMin - 0.5 && angle <= r.targetMax + 0.5 : false;
    const wedge = r && f.wr > 0 ? (() => {
        const d1 = f.dir(r.targetMin), d2 = f.dir(r.targetMax);
        const p1 = along(f.joint, d1, f.wr), p2 = along(f.joint, d2, f.wr);
        return `M${f.joint[0]},${f.joint[1]} L${p1[0]},${p1[1]} A${f.wr},${f.wr} 0 0 ${d2 > d1 ? 1 : 0} ${p2[0]},${p2[1]} Z`;
    })() : null;
    const ink = "#2f6f68";
    return <svg viewBox="40 40 330 320" className="w-full h-full" role="img" aria-label={`Animated demo of ${ex.name}`}>
        {kind === "kneeSeated" && <g fill="#cfdedb"><rect x="118" y="212" width="122" height="10" rx="4" /><rect x="122" y="120" width="10" height="100" rx="4" /><rect x="124" y="220" width="8" height="120" rx="3" /><rect x="226" y="220" width="8" height="120" rx="3" /></g>}
        <line x1="60" x2="350" y1="342" y2="342" stroke="#cfdedb" strokeWidth="3" />
        {wedge && <path d={wedge} fill={inTarget ? "#bfe3d7" : "#e3f1ed"} />}
        {f.faded.map(([p, q], i) => <line key={"f" + i} x1={p[0]} y1={p[1]} x2={q[0]} y2={q[1]} stroke="#b9cbc8" strokeWidth={small ? 9 : 11} strokeLinecap="round" />)}
        <circle cx={f.head[0]} cy={f.head[1]} r="17" fill={ink} />
        {f.seg.map(([p, q], i) => <line key={i} x1={p[0]} y1={p[1]} x2={q[0]} y2={q[1]} stroke={ink} strokeWidth={small ? 9 : 11} strokeLinecap="round" />)}
        {!small && f.measured.map((p, i) => <circle key={i} cx={p[0]} cy={p[1]} r={i === 1 ? 7 : 5.5} fill="#fff" stroke={i === 1 ? (inTarget ? "#2e9c7f" : "#e0a04f") : "#94a3b8"} strokeWidth="3" />)}
        {!small && <text x={f.label[0]} y={f.label[1]} fontSize="15" fontWeight="700" fill={inTarget ? "#2e9c7f" : "#a66e22"} fontFamily="DM Sans, Arial, sans-serif">{Math.round(angle)}°</text>}
    </svg>;
}

function MiniFigure({ ex }: { ex: Exercise }) {
    const r = ex.detection.angles[0];
    return <div className="w-[130px] h-[130px]"><DemoSvg ex={ex} angle={r ? (r.targetMin + r.targetMax) / 2 : 90} small /></div>;
}

function videoEmbed(url: string) {
    const yt = url.match(/(?:youtube\.com\/(?:watch\?v=|shorts\/|embed\/)|youtu\.be\/)([\w-]{6,})/);
    if (yt) return <iframe className="w-full aspect-video rounded-lg" src={`https://www.youtube.com/embed/${yt[1]}`} title="Demo video" allow="accelerometer; encrypted-media; picture-in-picture" allowFullScreen />;
    return <video className="w-full rounded-lg bg-black" src={url} controls playsInline />;
}

function DemoPanel({ ex }: { ex: Exercise }) {
    const r = ex.detection.angles[0];
    const { angle, phase } = useDemoAngle(ex);
    const inTarget = r ? angle >= r.targetMin - 0.5 && angle <= r.targetMax + 0.5 : false;
    const label = { rest: "Starting position", move: "Moving to target", hold: ex.detection.holdSeconds ? `Hold ${ex.detection.holdSeconds}s` : "At target", return: "Returning slowly" }[phase];
    return <div>
        <div className="flex justify-between items-start gap-3 flex-wrap"><div><h2 className="section-title">Movement demo</h2><p className="section-sub">Animated from this exercise's angle rules, the same rules the app uses to check reps</p></div><Status text={label} tone={inTarget ? "green" : "blue"} /></div>
        <div className="mx-auto mt-2 w-full max-w-[460px] aspect-square"><DemoSvg ex={ex} angle={angle} /></div>
        {r && <div className="mt-2"><div className="flex justify-between text-[11px] text-slate-500 mb-1.5"><span>{r.name} angle: <b className="text-slate-700">{Math.round(angle)}°</b></span><span>target {r.targetMin}–{r.targetMax}°</span></div>
            <div className="relative h-2.5 rounded-full bg-[#eef2f1]">{(() => { const lo = Math.min(r.startMin, r.targetMin) - 10, hi = Math.max(r.startMax, r.targetMax) + 10, w = (v: number) => ((v - lo) / (hi - lo)) * 100; return <><span className="absolute inset-y-0 rounded-full bg-[#bfe3d7]" style={{ left: `${w(r.targetMin)}%`, width: `${w(r.targetMax) - w(r.targetMin)}%` }} /><span className="absolute -top-1 w-1.5 h-4.5 rounded bg-[#2f6f68]" style={{ left: `calc(${w(angle)}% - 3px)`, height: 18 }} /></>; })()}</div>
        </div>}
        <p className="mt-4 text-[11px] text-slate-400">Green zone = where a rep counts as correct. White dots = the 3 YOLO body points used to measure the angle.</p>
    </div>;
}

function StepList({ ex }: { ex: Exercise }) {
    const { phase } = useDemoAngle(ex);
    const last = Math.max(0, ex.steps.length - 1);
    const current = phase === "rest" ? 0 : phase === "move" ? Math.min(1, last) : phase === "hold" ? Math.min(2, last) : last;
    return <ol className="mt-4 space-y-2">{ex.steps.map((st, i) => <li key={i} className={`flex gap-3 rounded-lg p-2.5 transition ${i === current ? "bg-[#eef6f4]" : ""}`}><span className={`milestone ${i === current ? "current" : ""}`}>{i + 1}</span><span className="text-xs text-slate-700 leading-5">{st.text}</span></li>)}{!ex.steps.length && <li className="text-xs text-slate-400">No steps written yet.</li>}</ol>;
}

/* ==================== ui/SuggestionList ==================== */

/* AI "next exercise" suggestions. The physio must approve each one. */

function SuggestionList({ compact = false }: { compact?: boolean }) {
    const { suggestions, patients, exercises, assignments, exerciseName } = useStore();
    const { assign: onEdit } = useNav();
    const [busy, setBusy] = useState("");
    const list = (compact ? suggestions.filter(s => s.status === "pending") : suggestions).slice().sort((a, b) => (a.status === "pending" ? 0 : 1) - (b.status === "pending" ? 0 : 1));
    const exName = (id: string) => exerciseName(id);
    const decide = async (s: Suggestion, status: Suggestion["status"]) => {
        setBusy(s.id);
        try { await decideSuggestion(s, status, exercises, assignments); }
        catch (e) { alert((e as Error).message); } finally { setBusy(""); }
    };
    if (!list.length) return <p className="px-5 md:px-6 pb-6 text-xs text-slate-400">No suggestions right now. They appear when a patient's accuracy on an exercise is {AI_THRESHOLD}% or higher over {AI_MIN_SESSIONS} sessions, and the exercise has a next step that works in the app.</p>;
    return <div>{list.map(s => {
        const p = patients.find(x => x.id === s.patientId);
        if (!p) return null;
        return <div key={s.id} className="suggestion-row">
            <div className={`avatar avatar-${p.tone}`}>{p.initials}</div>
            <div className="flex-1 min-w-[min(100%,240px)]">
                <div className="flex items-center gap-2 flex-wrap"><p className="text-[13px] font-semibold text-[#20363f]">{p.name}</p><span className="quality-pill">{s.accuracy}% accuracy</span></div>
                <p className="mt-1.5 text-xs text-slate-600"><span className="text-slate-400">{exName(s.fromExerciseId)}</span> <Icon name="arrow" size={12} className="inline -mt-0.5 text-slate-400" /> <b className="text-[#2e726b]">{exName(s.toExerciseId)}</b></p>
                {!compact && <p className="mt-1 text-[11px] text-slate-400">{s.reason}</p>}
            </div>
            {s.status === "pending" ? <div className="flex gap-2 shrink-0 flex-wrap">
                <button disabled={busy === s.id} onClick={() => decide(s, "approved")} className="primary-btn !py-2"><Icon name="check" size={14} /> Approve & assign</button>
                {!compact && <button onClick={() => onEdit(s.patientId, s.toExerciseId)} className="secondary-btn !py-2"><Icon name="edit" size={14} /> Edit first</button>}
                <button disabled={busy === s.id} onClick={() => decide(s, "rejected")} className="secondary-btn !py-2"><Icon name="x" size={14} />{!compact && " Reject"}</button>
            </div> : <div className="flex items-center gap-2 shrink-0"><Status text={s.status === "approved" ? "Approved · assigned" : "Rejected"} tone={s.status === "approved" ? "green" : "red"} />{s.status === "rejected" && <button onClick={() => decide(s, "pending")} className="text-[11px] font-semibold text-[#34776f]">Undo</button>}</div>}
        </div>;
    })}</div>;
}

/* ==================== layout/Shell ==================== */

/* The frame around every page: login screen, sidebar and top bar. */

const navItems: { label: string; view: View; icon: IconName }[] = [
    { label: "Overview", view: "overview", icon: "grid" },
    { label: "Patients", view: "patients", icon: "users" },
    { label: "Assign exercises", view: "prescriptions", icon: "clipboard" },
    { label: "Exercise library", view: "library", icon: "activity" },
    { label: "Exercise analytics", view: "analytics", icon: "chart" },
    { label: "Research & export", view: "research", icon: "flask" },
    { label: "Messages", view: "messages", icon: "message" },
    { label: "Alerts", view: "alerts", icon: "bell" },
    { label: "Settings", view: "settings", icon: "settings" },
];

function Login({ onLogin }: { onLogin: () => void }) {
    return <div className="min-h-screen bg-[#f3f7f6] grid lg:grid-cols-[1.08fr_.92fr]">
        <section className="hidden lg:flex bg-[#0c3438] relative overflow-hidden p-14 xl:p-20 flex-col justify-between text-white">
            <div className="login-glow" /><Logo dark />
            <div className="relative max-w-[620px]">
                <h1 className="text-[48px] xl:text-[56px] leading-[1.08] font-semibold tracking-[-.045em]">See every rep.<br />Step in sooner.</h1>
                <p className="mt-6 max-w-[530px] text-[16px] leading-7 text-[#bad0d0]">Your patients exercise at home with the MoveKaki app. AI pose detection counts their reps and checks their form, and the results appear here.</p>
            </div>
            <p className="relative text-xs text-[#78989a]">MoveKaki</p>
        </section>
        <section className="flex items-center justify-center p-7 sm:p-12">
            <form onSubmit={e => { e.preventDefault(); onLogin(); }} className="w-full max-w-[440px] space-y-5">
                <div className="lg:hidden mb-8"><Logo /></div>
                <div><p className="text-sm font-semibold text-[#34766f] mb-3">PHYSIOTHERAPIST PORTAL</p><h2 className="text-[34px] font-semibold tracking-[-.035em] text-[#172b35]">Welcome back</h2><p className="mt-2 text-[15px] text-slate-500">Login is not connected yet. Click sign in to continue.</p></div>
                <label className="field-label">Work email<input className="input" type="email" placeholder="you@clinic.sg" /></label>
                <label className="field-label">Password<input className="input" type="password" /></label>
                <button className="primary-btn w-full justify-center py-3.5">Sign in <Icon name="arrow" size={17} /></button>
            </form>
        </section>
    </div>;
}

function Sidebar({ active, go, onLogout, mobileOpen, setMobileOpen, badges }: { active: View; go: (v: View) => void; onLogout: () => void; mobileOpen: boolean; setMobileOpen: (v: boolean) => void; badges: Partial<Record<View, number>> }) {
    const { physio } = useStore();
    return <>
        {mobileOpen && <button className="fixed inset-0 z-30 bg-slate-950/30 lg:hidden" onClick={() => setMobileOpen(false)} aria-label="Close navigation" />}
        <aside className={`fixed lg:sticky inset-y-0 left-0 z-40 h-screen w-[248px] bg-[#10383c] text-white flex flex-col transition-transform duration-200 ${mobileOpen ? "translate-x-0" : "-translate-x-full lg:translate-x-0"}`}>
            <div className="h-[82px] flex items-center px-7 border-b border-white/[.07]"><Logo dark /></div>
            <nav className="flex-1 px-3 py-6 space-y-1 overflow-y-auto">
                <p className="px-4 mb-3 text-[10px] font-bold tracking-[.16em] text-[#6e9999]">WORKSPACE</p>
                {navItems.map(item => {
                    const selected = active === item.view || (item.view === "patients" && ["patient", "session"].includes(active)) || (item.view === "library" && (active === "exercise" || active === "exerciseView"));
                    const badge = badges[item.view] || 0;
                    return <button key={item.view} onClick={() => { go(item.view); setMobileOpen(false); }} className={`nav-item ${selected ? "nav-active" : ""}`}><Icon name={item.icon} size={18} /><span className="flex-1 text-left">{item.label}</span>{badge > 0 && <span className={`${item.view === "alerts" ? "bg-[#d66c5a]" : "bg-[#c8913f]"} min-w-5 h-5 px-1 rounded-full grid place-items-center text-[10px] font-bold`}>{badge}</span>}</button>;
                })}
            </nav>
            <div className="p-3 border-t border-white/[.07]"><div className="flex items-center gap-3 p-3"><div className="avatar bg-[#d9ebe7] text-[#285f5a]">{(physio?.name || PHYSIO_ID).split(" ").filter(Boolean).slice(0, 2).map(w => w[0]).join("").toUpperCase()}</div><div className="min-w-0 flex-1"><p className="text-[13px] font-semibold truncate">{physio?.name || PHYSIO_ID}</p><p className="text-[10px] text-[#7ea0a0] truncate">{physio?.clinic || ""}</p></div><button onClick={onLogout} className="text-[#7ea0a0] hover:text-white" title="Sign out"><Icon name="logout" size={17} /></button></div></div>
        </aside>
    </>;
}

function Header({ title, setMobileOpen, go, dbState }: { title: string; setMobileOpen: (v: boolean) => void; go: (v: View) => void; dbState: string }) {
    return <header className="h-[82px] bg-white border-b border-slate-200/80 flex items-center justify-between px-5 md:px-8 sticky top-0 z-20">
        <div className="flex items-center gap-3"><button onClick={() => setMobileOpen(true)} className="lg:hidden rounded-lg border border-slate-200 p-2"><Icon name="filter" /></button><h1 className="text-[20px] font-semibold tracking-[-.02em] text-[#182e38]">{title}</h1></div>
        <div className="flex items-center gap-2 sm:gap-3">
            <span className={`sync-pill hidden md:flex ${dbState === "error" ? "!bg-[#fae8e4] !text-[#b85345]" : dbState === "loading" ? "!bg-[#fff3df] !text-[#a66e22]" : ""}`}><i /> {dbState === "live" ? "Live · Firebase" : dbState === "loading" ? "Connecting…" : "Database error"}</span>
            <button onClick={() => go("prescriptions")} className="primary-btn hidden sm:flex"><Icon name="plus" size={16} /> Assign exercise</button>
        </div>
    </header>;
}

/* ==================== pages/Overview ==================== */

function Overview() {
    const { patients, sessions, suggestions } = useStore();
    const { go, openPatient } = useNav();
    const series = dailySeries(sessions);
    const withAdh = patients.filter(p => p.adherence !== null);
    const high = withAdh.filter(p => p.adherence! >= 80).length, mod = withAdh.filter(p => p.adherence! >= 60 && p.adherence! < 80).length, low = withAdh.filter(p => p.adherence! < 60).length;
    const total = Math.max(1, high + mod + low);
    const active = patients.filter(p => p.lastDate && Date.now() - p.lastDate.getTime() < 7 * DAY).length;
    const attention = patients.filter(p => ["Low adherence", "Needs attention", "Not started"].includes(p.status));
    const recent = patients.filter(p => p.lastDate).sort((a, b) => b.lastDate!.getTime() - a.lastDate!.getTime()).slice(0, 5);
    return <Page>
        <div className="mb-7"><p className="text-[22px] md:text-[26px] font-semibold tracking-[-.035em] text-[#18313a]">Overview</p><p className="mt-1 text-sm text-slate-500">Live from your Firebase database.</p></div>
        <div className="grid grid-cols-2 xl:grid-cols-4 gap-3.5">
            <StatCard label="Registered patients" value={String(patients.length)} detail={`${patients.filter(p => p.linked).length} linked to the app`} icon="users" />
            <StatCard label="Exercised this week" value={String(active)} detail={patients.length ? `${Math.round((active / patients.length) * 100)}% of patients` : ""} icon="activity" tone="blue" />
            <StatCard label="Low adherence" value={String(low)} detail="Below 60% in 7 days" icon="chart" tone="amber" />
            <StatCard label="AI suggestions to review" value={String(suggestions.filter(s => s.status === "pending").length)} detail={`Accuracy ${AI_THRESHOLD}%+`} icon="spark" tone="red" />
        </div>
        <div className="grid xl:grid-cols-[1.6fr_.85fr] gap-4 mt-4">
            <section className="card p-5 md:p-6"><h2 className="section-title">Average exercise accuracy</h2><p className="section-sub">All patients · last 14 days</p><div className="mt-4"><LineChart id="overview-chart" values={series.map(s => s.accuracy)} labels={series.map(s => s.label)} /></div></section>
            <section className="card p-5 md:p-6">
                <h2 className="section-title">Adherence distribution</h2><p className="section-sub">Sessions done vs assigned · last 7 days</p>
                <div className="flex items-center gap-6 mt-7">
                    <div className="donut" style={{ background: `conic-gradient(#4d9185 0 ${(high / total) * 100}%, #e0a04f ${(high / total) * 100}% ${((high + mod) / total) * 100}%, #d36959 ${((high + mod) / total) * 100}%)` }}><div><strong>{pct(avg(withAdh.map(p => p.adherence!)))}</strong><span>average</span></div></div>
                    <div className="space-y-3 flex-1">{([["High (80%+)", high, "#4d9185"], ["Moderate", mod, "#e0a04f"], ["Low (<60%)", low, "#d36959"]] as const).map(([l, n, c]) => <div key={l} className="flex items-center text-[11px]"><span className="w-2 h-2 rounded-full mr-2.5" style={{ background: c }} /><span className="text-slate-500 flex-1">{l}</span><b className="text-slate-700">{n}</b></div>)}</div>
                </div>
            </section>
        </div>
        <section className="card overflow-hidden mt-4">
            <div className="p-5 md:p-6 flex justify-between items-center gap-3"><div><div className="ai-heading"><span><Icon name="spark" size={15} /> AI-suggested next exercises</span></div><p className="section-sub mt-2">Nothing is assigned until you approve it.</p></div><button onClick={() => go("prescriptions")} className="text-xs font-semibold text-[#34776f] shrink-0">Review all</button></div>
            <SuggestionList compact />
        </section>
        <div className="grid xl:grid-cols-2 gap-4 mt-4">
            <section className="card overflow-hidden"><div className="p-5 md:p-6"><h2 className="section-title">Patients requiring attention</h2><p className="section-sub">Not started, inactive or low accuracy</p></div>
                {attention.length ? attention.map(p => <button key={p.id} onClick={() => openPatient(p.id)} className="patient-row w-full text-left"><div className={`avatar avatar-${p.tone}`}>{p.initials}</div><div className="min-w-0 flex-1"><p className="text-[13px] font-semibold text-[#20363f]">{p.name}</p><p className="text-[11px] text-slate-400 truncate">{p.program}</p></div><Status text={p.status} tone={toneFor(p.status)} /><Icon name="chevron" size={16} className="text-slate-300" /></button>) : <Empty text="Everyone is on track." />}
            </section>
            <section className="card overflow-hidden"><div className="p-5 md:p-6"><h2 className="section-title">Recently active</h2><p className="section-sub">Latest exercise sessions</p></div>
                {recent.length ? recent.map(p => <button key={p.id} onClick={() => openPatient(p.id)} className="patient-row w-full text-left"><div className={`avatar avatar-${p.tone}`}>{p.initials}</div><div className="min-w-0 flex-1"><p className="text-[13px] font-semibold text-[#20363f]">{p.name}</p><p className="text-[11px] text-slate-400 truncate">{p.exercise}</p></div><span className="text-[11px] text-slate-500">{p.last}</span>{p.accuracy !== null && <span className="quality-pill">{p.accuracy}%</span>}</button>) : <Empty text="No sessions yet." />}
            </section>
        </div>
    </Page>;
}

/* ==================== pages/Patients ==================== */

function AddPatientButton({ onAdded }: { onAdded: (id: string) => void }) {
    const [open, setOpen] = useState(false);
    const [f, setF] = useState({ name: "", age: "", gender: "female", condition: "" });
    const [saving, setSaving] = useState(false);
    const [err, setErr] = useState("");
    const [done, setDone] = useState<{ id: string; code: string } | null>(null);
    const save = async (e: React.FormEvent) => {
        e.preventDefault();
        if (!f.name.trim()) return setErr("Enter the patient's name.");
        setSaving(true); setErr("");
        try {
            setDone(await addPatient(f));
        } catch (e2) { setErr((e2 as Error).message); } finally { setSaving(false); }
    };
    const close = () => { setOpen(false); setDone(null); setF({ name: "", age: "", gender: "female", condition: "" }); };
    return <>
        <button onClick={() => setOpen(true)} className="primary-btn"><Icon name="plus" size={16} /> Add patient</button>
        {open && <Modal title={done ? "Patient added" : "Add patient"} onClose={close}>
            {done ? <div className="text-center"><p className="text-sm text-slate-600">Give this code to the patient to enter in the MoveKaki app:</p><p className="mt-4 text-[34px] font-bold tracking-[.2em] text-[#2e726b]">{done.code}</p><div className="flex gap-2 justify-center mt-6"><button onClick={() => { const id = done.id; close(); onAdded(id); }} className="primary-btn">Open patient</button><button onClick={close} className="secondary-btn">Done</button></div></div> :
                <form onSubmit={save} className="space-y-4">
                    <label className="field-label">Full name<input className="input" value={f.name} onChange={e => setF({ ...f, name: e.target.value })} autoFocus /></label>
                    <div className="grid grid-cols-2 gap-3"><label className="field-label">Age<input className="input" type="number" value={f.age} onChange={e => setF({ ...f, age: e.target.value })} /></label><label className="field-label">Gender<select className="input" value={f.gender} onChange={e => setF({ ...f, gender: e.target.value })}><option value="female">Female</option><option value="male">Male</option></select></label></div>
                    <label className="field-label">Condition<input className="input" value={f.condition} onChange={e => setF({ ...f, condition: e.target.value })} placeholder="e.g. Post knee replacement (right)" /></label>
                    {err && <p className="text-xs text-[#b85345]">{err}</p>}
                    <button disabled={saving} className="primary-btn w-full justify-center">{saving ? "Saving…" : "Save to database"}</button>
                </form>}
        </Modal>}
    </>;
}

function PatientDirectory() {
    const { patients } = useStore();
    const { openPatient } = useNav();
    const [filter, setFilter] = useState("All patients");
    const [search, setSearch] = useState("");
    const filtered = useMemo(() => patients.filter(p => (p.name.toLowerCase().includes(search.toLowerCase()) || p.id.toLowerCase().includes(search.toLowerCase())) && (filter === "All patients" || p.status === filter || (filter === "Active" && ["Active", "On track"].includes(p.status)))), [patients, search, filter]);
    return <Page>
        <PageIntro title="Patients" sub="Live from the Firestore 'patients' collection." action={<AddPatientButton onAdded={openPatient} />} />
        <div className="card">
            <div className="p-5 border-b border-slate-100"><div className="search-box"><Icon name="search" size={17} /><input value={search} onChange={e => setSearch(e.target.value)} placeholder="Search by patient name or ID..." /></div>
                <div className="flex gap-1.5 mt-5 overflow-x-auto pb-1">{["All patients", "Active", "Not started", "Low adherence", "Needs attention", "No exercises"].map(f => <button key={f} onClick={() => setFilter(f)} className={`filter-chip ${filter === f ? "selected" : ""}`}>{f}{f === "All patients" && <span>{patients.length}</span>}</button>)}</div>
            </div>
            <div className="overflow-x-auto"><table className="data-table"><thead><tr><th>Patient</th><th>Condition</th><th>Exercises</th><th>Adherence (7d)</th><th>Accuracy (7d)</th><th>Last session</th><th>Status</th><th /></tr></thead>
                <tbody>{filtered.map(p => <tr key={p.id} onClick={() => openPatient(p.id)} className="cursor-pointer">
                    <td><div className="flex items-center gap-3"><div className={`avatar avatar-${p.tone}`}>{p.initials}</div><div><p className="font-semibold text-[#263d45]">{p.name}</p><p className="text-[10px] text-slate-400">{p.id}{p.age ? ` · ${p.age} years` : ""}</p></div></div></td>
                    <td className="text-slate-600 max-w-[200px]">{p.program || "—"}</td><td className="text-slate-600 max-w-[200px]">{p.exercise}</td>
                    <td>{p.adherence === null ? <span className="text-slate-400">—</span> : <div className="flex items-center gap-2"><div className="progress"><span style={{ width: `${p.adherence}%` }} className={p.adherence < 60 ? "low" : ""} /></div><b>{p.adherence}%</b></div>}</td>
                    <td>{p.accuracy === null ? <span className="text-slate-400">—</span> : <span className={`score ${p.accuracy < 65 ? "score-low" : ""}`}>{p.accuracy}</span>}</td>
                    <td className="text-slate-500">{p.last}</td><td><Status text={p.status} tone={toneFor(p.status)} /></td>
                    <td><button onClick={async e => { e.stopPropagation(); await deletePatientEverywhere(p); }} className="text-slate-300 hover:text-[#b85345] p-1" title={`Delete ${p.name}`}><Icon name="trash" size={16} /></button></td>
                </tr>)}</tbody></table>
                {!filtered.length && <Empty text={patients.length ? "No patients match this filter." : "No patients yet. Click Add patient."} />}
            </div>
        </div>
    </Page>;
}

/* ==================== pages/PatientProfile ==================== */

/* ---------- "All saved details": the patient's database record as a readable table ---------- */

const recordLabels: Record<string, string> = {
    name: "Name", username: "Username", age: "Age", gender: "Gender", condition: "Condition",
    physioId: "Physiotherapist", createdAt: "Added on", lastActive: "Last active in the app",
    uid: "App account", accountUid: "App account", linkCode: "Link code", fcmToken: "Reminder notifications",
    streak: "Streak (days)", badges: "Badges", points: "Points",
    lastSessionAt: "Last session", sessionsCompleted: "Sessions completed", adherence7d: "Adherence (7 days)", accuracy7d: "Accuracy (7 days)",
};
/** "lastSessionAt" -> "Last session at" for any field without a label above */
const humanize = (k: string) => recordLabels[k] ?? k.replace(/([A-Z])/g, " $1").replace(/^./, c => c.toUpperCase());

function formatRecordValue(key: string, v: unknown): string {
    if (v === null || v === undefined || v === "") return "—";
    if (typeof v === "boolean") return v ? "Yes" : "No";
    // Firestore timestamps, and dates saved as milliseconds (e.g. lastActive)
    const asDate = typeof v === "object" && v !== null && ("seconds" in v || typeof (v as { toDate?: unknown }).toDate === "function") ? toDate(v)
        : typeof v === "number" && v > 1e12 && /(At|Active|Date)$/i.test(key) ? new Date(v) : null;
    if (asDate) return `${fmtDate(asDate)}, ${fmtTime(asDate)}`;
    if (key === "fcmToken") return "Set up";
    if ((key === "uid" || key === "accountUid") && typeof v === "string") return `Linked (${v.slice(0, 4)}…${v.slice(-4)})`;
    if ((key === "adherence7d" || key === "accuracy7d") && typeof v === "number") return `${v}%`;
    if (Array.isArray(v)) return v.length ? v.map(x => (typeof x === "object" ? JSON.stringify(x) : String(x))).join(", ") : "—";
    return String(v);
}

/** Flattens nested groups (e.g. a.b) into "A · B" rows. */
/** App-only fields the physio doesn't need (game pet, notification token, app's own summary). */
const hiddenRecordFields = new Set(["pet", "fcmToken", "stats", "points", "badges"]);

function recordRows(raw: Record<string, unknown>) {
    const order = ["name", "username", "age", "gender", "condition", "physioId", "createdAt", "lastActive", "accountUid", "uid", "linkCode", "streak", "badges", "points", "pet", "stats", "fcmToken"];
    const keys = Object.keys(raw).sort((a, b) => (order.indexOf(a) + 1 || 99) - (order.indexOf(b) + 1 || 99) || a.localeCompare(b));
    const rows: [string, string][] = [];
    for (const k of keys) {
        if (hiddenRecordFields.has(k)) continue;
        const v = raw[k];
        const isGroup = v !== null && typeof v === "object" && !Array.isArray(v) && !("seconds" in (v as object)) && typeof (v as { toDate?: unknown }).toDate !== "function";
        if (isGroup) for (const [sk, sv] of Object.entries(v as Record<string, unknown>)) rows.push([`${humanize(k)} · ${humanize(sk)}`, formatRecordValue(sk, sv)]);
        else rows.push([humanize(k), formatRecordValue(k, v)]);
    }
    return rows;
}

function PatientRecordTable({ raw }: { raw: Record<string, unknown> }) {
    const rows = recordRows(raw);
    return <details className="card mt-4 overflow-hidden">
        <summary className="p-5 md:p-6 section-title cursor-pointer">All saved details</summary>
        <p className="section-sub px-5 md:px-6 -mt-3 mb-4">Everything stored for this patient in the database</p>
        <table className="data-table !min-w-0"><tbody>{rows.map(([label, value]) => <tr key={label}><td className="w-[38%] text-slate-500">{label}</td><td className="font-semibold text-[#263d45] break-words">{value}</td></tr>)}</tbody></table>
    </details>;
}

/* ---------- EQ-5D on the patient page: every form, one form's answers, and comparing two forms ---------- */

const EQ5D_LEVELS = ["No problems", "Slight problems", "Moderate problems", "Severe problems", "Extreme problems / unable"];
const eqLevelText = (n: number) => (n >= 1 && n <= 5 ? `${n} · ${EQ5D_LEVELS[n - 1]}` : "—");
const eqLevelTone = (n: number) => (n <= 1 ? "green" : n === 2 ? "blue" : n === 3 ? "amber" : "red");
const fmtIndex = (n: number | null) => (n === null ? "—" : n.toFixed(3));

/** Change between two forms. Dimensions: lower level = better. VAS and index: higher = better. */
function eqChange(from: number | null, to: number | null, higherIsBetter: boolean, digits = 0) {
    if (from === null || to === null) return { text: "—", tone: "slate" };
    const diff = to - from;
    if (Math.abs(diff) < 1e-9) return { text: "No change", tone: "slate" };
    const better = higherIsBetter ? diff > 0 : diff < 0;
    return { text: `${better ? "Better" : "Worse"} (${diff > 0 ? "+" : ""}${diff.toFixed(digits)})`, tone: better ? "green" : "red" };
}

/** Index (0–1, left axis) and VAS (0–100, right axis) over time. */
function EQTrendChart({ id, forms }: { id: string; forms: EQ5D[] }) {
    const W = 640, H = 230, L = 40, R = 40, T = 16, B = 28;
    const n = forms.length;
    const x = (i: number) => (n === 1 ? (L + W - R) / 2 : L + (i * (W - L - R)) / (n - 1));
    const y = (frac: number) => T + (1 - frac) * (H - T - B);
    const idx = forms.map((f, i) => (f.index === null ? null : ([x(i), y(Math.max(0, Math.min(1, f.index)))] as const)));
    const vas = forms.map((f, i) => [x(i), y(f.vas / 100)] as const);
    const line = (pts: (readonly [number, number] | null)[]) => pts.filter(Boolean).map(p => `${p![0]},${p![1]}`).join(" ");
    return <svg id={id} viewBox={`0 0 ${W} ${H}`} className="w-full h-auto" fontFamily="DM Sans, Arial, sans-serif">
        <rect width={W} height={H} fill="#ffffff" />
        {[0, 0.25, 0.5, 0.75, 1].map(v => <g key={v}><line x1={L} x2={W - R} y1={y(v)} y2={y(v)} stroke="#e2e8f0" strokeDasharray="4 4" /><text x={L - 8} y={y(v) + 3} fontSize="10" fill="#3f827b" textAnchor="end">{v.toFixed(2)}</text><text x={W - R + 8} y={y(v) + 3} fontSize="10" fill="#c8913f">{Math.round(v * 100)}</text></g>)}
        {forms.map((f, i) => <text key={f.id} x={x(i)} y={H - 8} fontSize="10" fill="#94a3b8" textAnchor="middle">{f.date ? fmtShort(f.date) : `Form ${i + 1}`}</text>)}
        {n > 1 && <polyline fill="none" stroke="#c8913f" strokeWidth="2.5" strokeDasharray="6 4" points={line(vas)} />}
        {n > 1 && <polyline fill="none" stroke="#3f827b" strokeWidth="2.5" points={line(idx)} />}
        {vas.map((p, i) => <circle key={"v" + i} cx={p[0]} cy={p[1]} r="3.5" fill="#fff" stroke="#c8913f" strokeWidth="2.5"><title>{`VAS ${forms[i].vas}`}</title></circle>)}
        {idx.map((p, i) => p && <circle key={"i" + i} cx={p[0]} cy={p[1]} r="4" fill="#fff" stroke="#3f827b" strokeWidth="2.5"><title>{`Index ${fmtIndex(forms[i].index)}`}</title></circle>)}
    </svg>;
}

function PatientEQ5D({ p }: { p: Patient }) {
    const { eq } = useStore();
    const forms = eq.filter(e => e.patientId === p.id).sort((a, b) => (a.date?.getTime() ?? 0) - (b.date?.getTime() ?? 0));
    const [openId, setOpenId] = useState("");
    const [fromId, setFromId] = useState("");
    const [toId, setToId] = useState("");
    if (!forms.length) return <section className="card mt-4 p-5 md:p-6"><h2 className="section-title">EQ-5D quality of life</h2><p className="mt-3 text-xs text-slate-400">No EQ-5D forms yet. They appear here when the patient fills one in on the app.</p></section>;
    const from = forms.find(f => f.id === fromId) ?? forms[0];
    const to = forms.find(f => f.id === toId) ?? forms[forms.length - 1];
    const open = forms.find(f => f.id === openId) ?? null;
    const label = (f: EQ5D, i: number) => `${f.date ? fmtDate(f.date) : `Form ${i + 1}`}${i === 0 ? " (first)" : i === forms.length - 1 ? " (latest)" : ""}`;
    const exportCsv = () => downloadBlob(toCSV([["patient", "filledAt", "healthState", "mobility", "selfCare", "usualActivities", "pain", "anxiety", "vas", "index", "valueSet"],
    ...forms.map(f => [p.name, f.date?.toISOString() ?? "", f.healthState, f.mobility, f.selfCare, f.usualActivities, f.pain, f.anxiety, f.vas, f.index, f.valueSet])]), "text/csv", `eq5d_${p.id}.csv`);
    const rows: [string, (f: EQ5D) => number | null, boolean, number][] = [
        ...eqDims.map(([k, l]) => [l, (f: EQ5D) => f[k] as number, false, 0] as [string, (f: EQ5D) => number | null, boolean, number]),
        ["VAS (patient's own rating, 0–100)", f => f.vas, true, 0],
        ["Health index", f => f.index, true, 3],
    ];
    return <>
        <div className="grid xl:grid-cols-[1.1fr_.9fr] gap-4 mt-4">
            <section className="card p-5 md:p-6">
                <div className="flex justify-between items-start gap-3 flex-wrap"><div><h2 className="section-title">EQ-5D over time</h2><p className="section-sub">{forms.length} form{forms.length === 1 ? "" : "s"} · index 1.000 = full health</p></div><ExportButtons id="eq-trend" name={`eq5d_trend_${p.id}`} /></div>
                <div className="mt-4"><EQTrendChart id="eq-trend" forms={forms} /></div>
                <div className="flex justify-center gap-6 text-[10px] text-slate-500 mt-2"><span className="flex items-center gap-2"><i className="w-5 h-0.5 inline-block bg-[#3f827b]" /> Health index (left)</span><span className="flex items-center gap-2"><i className="w-5 h-0.5 inline-block bg-[#c8913f]" /> VAS (right)</span></div>
            </section>
            <section className="card p-5 md:p-6">
                <h2 className="section-title">Compare two forms</h2><p className="section-sub">Pick any two of {p.call}'s forms</p>
                {forms.length < 2 ? <p className="mt-4 text-xs text-slate-400">Only one form so far. A comparison appears after the next one.</p> : <>
                    <div className="grid grid-cols-2 gap-3 mt-4">
                        <label className="field-label">From<select className="input" value={from.id} onChange={e => setFromId(e.target.value)}>{forms.map((f, i) => <option key={f.id} value={f.id}>{label(f, i)}</option>)}</select></label>
                        <label className="field-label">To<select className="input" value={to.id} onChange={e => setToId(e.target.value)}>{forms.map((f, i) => <option key={f.id} value={f.id}>{label(f, i)}</option>)}</select></label>
                    </div>
                    <table className="data-table !min-w-0 mt-4"><thead><tr><th></th><th>From</th><th>To</th><th>Change</th></tr></thead>
                        <tbody>{rows.map(([l, get, higher, digits]) => { const c = eqChange(get(from), get(to), higher, digits); const show = (f: EQ5D) => { const v = get(f); return v === null ? "—" : digits ? v.toFixed(digits) : String(v); }; return <tr key={l}><td className="text-slate-600">{l}</td><td className="font-semibold">{show(from)}</td><td className="font-semibold">{show(to)}</td><td><Status text={c.text} tone={c.tone} /></td></tr>; })}</tbody>
                    </table>
                    <p className="mt-3 text-[10px] text-slate-400">Dimensions: 1 = no problems … 5 = extreme, so a lower number is better.</p>
                </>}
            </section>
        </div>
        <section className="card mt-4 overflow-hidden">
            <div className="p-5 md:p-6 flex justify-between items-start gap-3 flex-wrap"><div><h2 className="section-title">EQ-5D forms</h2><p className="section-sub">Every form {p.call} filled in · click one to see the answers</p></div><button onClick={exportCsv} className="secondary-btn !py-2"><Icon name="download" size={14} /> CSV</button></div>
            <div className="overflow-x-auto"><table className="data-table !min-w-[760px]"><thead><tr><th>Filled in</th><th>Health state</th>{eqDims.map(([, l]) => <th key={l}>{l}</th>)}<th>VAS</th><th>Index</th><th /></tr></thead>
                <tbody>{forms.slice().reverse().map(f => <tr key={f.id} onClick={() => setOpenId(openId === f.id ? "" : f.id)} className={`cursor-pointer ${openId === f.id ? "!bg-[#eef6f4]" : ""}`}>
                    <td>{f.date ? `${fmtDate(f.date)}, ${fmtTime(f.date)}` : "—"}</td><td className="font-semibold">{f.healthState}</td>
                    {eqDims.map(([k]) => <td key={k}><Status text={String(f[k])} tone={eqLevelTone(f[k] as number)} /></td>)}
                    <td>{f.vas}</td><td className="font-semibold">{fmtIndex(f.index)}</td><td><Icon name="chevron" size={15} className="text-slate-300" /></td>
                </tr>)}</tbody></table></div>
            {open && <div className="border-t border-slate-100 p-5 md:p-6 bg-[#fafcfb]">
                <div className="flex justify-between items-start gap-3 flex-wrap"><div><h3 className="section-title">Answers on {open.date ? `${fmtDate(open.date)}, ${fmtTime(open.date)}` : "this form"}</h3><p className="section-sub">Health state {open.healthState} · index {fmtIndex(open.index)}{open.valueSet ? ` (${open.valueSet})` : ""}</p></div><button onClick={() => setOpenId("")} className="text-slate-400"><Icon name="x" /></button></div>
                <div className="grid sm:grid-cols-2 xl:grid-cols-3 gap-3 mt-4">
                    {eqDims.map(([k, l]) => <div key={k} className="metric-box !p-4"><p className="meta-label">{l}</p><p className="mt-2"><Status text={eqLevelText(open[k] as number)} tone={eqLevelTone(open[k] as number)} /></p></div>)}
                    <div className="metric-box !p-4"><p className="meta-label">VAS (own health rating)</p><p className="mt-2 text-lg font-semibold text-[#203841]">{open.vas} <span className="text-xs text-slate-400">/ 100</span></p><div className="progress !w-full mt-2"><span style={{ width: `${Math.min(100, open.vas)}%` }} /></div></div>
                </div>
            </div>}
        </section>
    </>;
}

function PatientProfile({ p }: { p: Patient }) {
    const { go, openSession, openExercise, assign: onEdit } = useNav();
    const sessions = p.sessions;
    const series = dailySeries(sessions);
    const unreviewed = p.unreviewed;
    return <Page>
        <button onClick={() => go("patients")} className="back-link">‹ Back to patients</button>
        <section className="card p-5 md:p-6">
            <div className="flex flex-col md:flex-row md:items-center gap-5">
                <div className={`avatar avatar-${p.tone} !w-16 !h-16 !text-lg`}>{p.initials}</div>
                <div className="flex-1"><div className="flex items-center gap-3 flex-wrap"><h2 className="text-2xl font-semibold tracking-[-.03em] text-[#18313a]">{p.name}</h2><Status text={p.status} tone={toneFor(p.status)} /></div><p className="mt-1 text-xs text-slate-400">{p.id}{p.age ? ` · ${p.age} years` : ""}{p.gender ? ` · ${p.gender}` : ""} · Added {fmtDate(p.createdAt)}</p></div>
                <div className="flex gap-2 flex-wrap"><button onClick={() => go("messages")} className="secondary-btn"><Icon name="message" size={15} /> Message</button><button onClick={() => onEdit(p.id, "")} className="primary-btn"><Icon name="clipboard" size={15} /> Assign exercise</button><button onClick={async () => { if (await deletePatientEverywhere(p)) go("patients"); }} className="secondary-btn !text-[#b85345]"><Icon name="trash" size={15} /> Delete</button></div>
            </div>
            <div className="grid grid-cols-2 lg:grid-cols-4 gap-5 mt-7 pt-6 border-t border-slate-100">
                {[["Condition", p.program || "—"], ["Physio", p.physioId || "—"], ["App", p.linked ? "Linked ✓" : `Not linked · code ${p.linkCode || "—"}`], ["Last session", p.last]].map(([l, v]) => <div key={l}><p className="meta-label">{l}</p><p className="mt-1 text-xs font-semibold text-slate-700">{v}</p></div>)}
            </div>
        </section>
        <div className="grid grid-cols-2 lg:grid-cols-4 gap-3.5 mt-4">
            <StatCard label="Adherence (7 days)" value={pct(p.adherence)} detail={p.adherence === null ? "No sessions yet" : p.adherence < ADHERENCE_TARGET ? `Below ${ADHERENCE_TARGET}% target` : "On target"} icon="calendar" tone={p.adherence !== null && p.adherence < 60 ? "amber" : "teal"} />
            <StatCard label="Accuracy (7 days)" value={pct(p.accuracy)} detail="correct reps / total" icon="spark" tone={p.accuracy !== null && p.accuracy < 65 ? "red" : "teal"} />
            <StatCard label="Sessions completed" value={String(p.sessionsCompleted)} detail={unreviewed ? `${unreviewed} not reviewed` : "all reviewed"} icon="check" />
            <StatCard label="EQ-5D index" value={(() => { const e = p.eqLatest ?? p.eqBaseline; return e && e.index !== null ? e.index.toFixed(2) : "—"; })()} detail={p.eqLatest && p.eqBaseline && p.eqLatest.index !== null && p.eqBaseline.index !== null ? `${(p.eqLatest.index - p.eqBaseline.index >= 0 ? "+" : "")}${(p.eqLatest.index - p.eqBaseline.index).toFixed(2)} since first form` : p.eqBaseline ? "one form so far" : "No forms yet"} icon="activity" tone="blue" />
        </div>
        <div className="grid xl:grid-cols-[1.35fr_.85fr] gap-4 mt-4">
            <section className="card p-5 md:p-6"><h2 className="section-title">Daily accuracy</h2><p className="section-sub">Last 14 days · the patient sees the same trend in the app</p><div className="mt-4"><LineChart id="patient-chart" values={series.map(s => s.accuracy)} labels={series.map(s => s.label)} /></div></section>
            <section className="card p-5 md:p-6"><h2 className="section-title">Exercise summary</h2><p className="section-sub">All sessions uploaded by the app</p>
                <div className="grid grid-cols-2 gap-3 mt-5">{[
                    ["Total reps", sessions.reduce((n, s) => n + s.totalReps, 0).toLocaleString()],
                    ["Average accuracy", pct(accuracyOf(sessions))],
                    ["Total exercise time", `${Math.round(sessions.reduce((n, s) => n + s.durationSec, 0) / 60)} min`],
                    ["Current streak", `${p.streak} day${p.streak === 1 ? "" : "s"}`],
                    ["Sessions completed", `${sessions.filter(s => s.completed).length} of ${sessions.length}`],
                    ["Average score", (() => { const sc = sessions.filter(s => s.score !== null); return sc.length ? String(Math.round(sc.reduce((n, s) => n + s.score!, 0) / sc.length)) : "—"; })()],
                ].map(([l, v]) => <div key={l} className="metric-box !p-4"><p className="meta-label">{l}</p><p className="mt-2 text-sm font-semibold text-[#203841]">{v}</p></div>)}</div>
            </section>
        </div>
        <PatientEQ5D p={p} />
        <section className="card mt-4 overflow-hidden"><div className="p-5 md:p-6"><h2 className="section-title">Current exercises</h2><p className="section-sub">Active assignments the app shows this patient</p></div>
            {p.assignments.length ? p.assignments.map(a => <div key={a.id} className="session-row"><div className="play-sm"><Icon name="activity" size={14} /></div><div className="flex-1"><button onClick={() => openExercise(a.exerciseId)} className="text-xs font-semibold text-slate-700 hover:text-[#2e726b] text-left">{a.exerciseName}</button><p className="text-[10px] text-slate-400">{a.targetReps} reps × {a.setsPerDay} set(s) · {a.daysPerWeek} days/week · reminder {a.reminderTime || "—"}{a.source === "ai" ? " · from AI suggestion" : ""}</p></div><span className="text-[10px] text-slate-400 hidden md:block">{a.startDate ? fmtShort(a.startDate) : ""} – {a.endDate ? fmtShort(a.endDate) : "no end"}</span><button onClick={() => stopAssignment(p.id, a.id)} className="secondary-btn !py-1.5">Stop</button></div>) : <Empty text="No active exercises. Click Assign exercise." />}
        </section>
        <section className="card mt-4 overflow-hidden"><div className="p-5 md:p-6"><h2 className="section-title">Exercise sessions</h2><p className="section-sub">Every session uploaded by the app · click one for the rep-by-rep results</p></div>
            {sessions.length ? sessions.map(s => <button key={s.id} onClick={() => openSession(s.id)} className="session-row w-full"><div className="play-sm"><Icon name="play" size={14} /></div><div className="flex-1 text-left"><p className="text-xs font-semibold text-slate-700">{s.exerciseName}</p><p className="text-[10px] text-slate-400">{s.startedAt ? `${fmtShort(s.startedAt)}, ${fmtTime(s.startedAt)}` : ""} · {Math.round(s.durationSec / 6) / 10} min{s.multiplayer ? " · with family" : ""}</p></div><div className="hidden sm:block"><p className="meta-label">{s.hasCorrectReps ? "Correct reps" : "Reps"}</p><p className="text-xs font-semibold">{s.hasCorrectReps ? `${s.correctReps} / ${s.totalReps}` : `${s.totalReps}${s.targetReps !== null ? ` / ${s.targetReps}` : ""}`}</p></div><div className="hidden md:block"><p className="meta-label">{s.maxAngle !== null ? "Max angle" : "Avg angle"}</p><p className="text-xs font-semibold">{(s.maxAngle ?? s.avgAngle) !== null ? `${s.maxAngle ?? s.avgAngle}°` : "—"}</p></div><div><p className="meta-label">Accuracy</p><p className="text-xs font-semibold">{s.accuracy}%</p></div>{s.score !== null && <div className="hidden lg:block"><p className="meta-label">Score</p><p className="text-xs font-semibold">{s.score}</p></div>}<Status text={s.reviewed ? "Reviewed" : "Not reviewed"} tone={s.reviewed ? "green" : "amber"} /><Icon name="chevron" size={15} className="text-slate-300" /></button>) : <Empty text="No sessions yet. They appear here when the patient exercises with the app." />}
        </section>
        <PatientRecordTable raw={p.raw} />
    </Page>;
}

/* ==================== pages/SessionResults ==================== */

function SessionResults({ p }: { p: Patient }) {
    const { go, sessionId } = useNav();
    const s = p.sessions.find(x => x.id === sessionId) || null;
    const [note, setNote] = useState("");
    const [saved, setSaved] = useState("");
    const loadedNote = s?.physioNote ?? "";
    useEffect(() => { setNote(n => n || loadedNote); }, [sessionId, loadedNote]);
    if (!s) return <Page><button onClick={() => go("patient")} className="back-link">‹ Back to {p.name}</button><div className="card"><Empty text="This session is no longer in the database." /></div></Page>;
    const review = async (reviewed: boolean) => {
        await reviewSession(p.id, s.id, note, reviewed);
        setSaved(reviewed ? "Saved and marked as reviewed." : "Note saved.");
    };
    return <Page>
        <button onClick={() => go("patient")} className="back-link">‹ Back to {p.name}</button>
        <PageIntro title={s.exerciseName} sub={`${p.name} · ${s.startedAt ? `${fmtDate(s.startedAt)}, ${fmtTime(s.startedAt)}` : ""}${s.completed ? "" : " · stopped early"}`} action={<Status text={s.reviewed ? "Reviewed" : "Not reviewed"} tone={s.reviewed ? "green" : "amber"} />} />
        <div className="grid grid-cols-2 md:grid-cols-3 xl:grid-cols-6 gap-3.5">
            <StatCard label={s.hasCorrectReps ? "Correct reps" : "Reps"} value={s.hasCorrectReps ? `${s.correctReps}/${s.totalReps}` : `${s.totalReps}${s.targetReps !== null ? `/${s.targetReps}` : ""}`} detail={s.hasCorrectReps ? "" : s.targetReps !== null ? "done / target" : ""} icon="check" />
            <StatCard label="Accuracy" value={`${s.accuracy}%`} detail="average of all reps" icon="spark" tone={s.accuracy < 65 ? "red" : "teal"} />
            <StatCard label="Max angle" value={s.maxAngle !== null ? `${s.maxAngle}°` : "—"} detail={s.targetAngle !== null ? `target ${s.targetAngle}°` : s.targetMin !== null ? `target ${s.targetMin}–${s.targetMax}°` : ""} icon="activity" tone="blue" />
            {s.score !== null ? <StatCard label="Score" value={String(s.score)} detail={s.scoreBreakdown ? `form ${s.scoreBreakdown.form} · reps ${s.scoreBreakdown.reps} · range ${s.scoreBreakdown.range}` : ""} icon="trophy" tone="blue" />
                : <StatCard label="Range" value={s.minAngle !== null && s.maxAngle !== null ? `${s.minAngle}–${s.maxAngle}°` : "—"} detail="min–max" icon="chart" tone="blue" />}
            <StatCard label="Corrections" value={s.correctionLog.length || s.corrections ? String(s.corrections || s.correctionLog.length) : "—"} detail="voice prompts" icon="message" tone="amber" />
            <StatCard label="Duration" value={`${Math.floor(s.durationSec / 60)}m ${s.durationSec % 60}s`} detail={s.multiplayer ? "with family" : ""} icon="clock" />
        </div>
        {s.angleTimeline.values.length > 0 && <section className="card p-5 md:p-6 mt-4"><div className="flex justify-between items-start gap-3 flex-wrap"><div><h2 className="section-title">Joint angle during the session</h2><p className="section-sub">Green band = target range · red markers = voice corrections from the app</p></div><ExportButtons id="angle-chart" name={`session_${s.id}_angle`} /></div><div className="mt-4"><AngleChart id="angle-chart" s={s} /></div></section>}
        <div className="grid xl:grid-cols-[1.3fr_.9fr] gap-4 mt-4">
            <section className="card overflow-hidden"><div className="p-5 md:p-6"><h2 className="section-title">Rep by rep</h2><p className="section-sub">How each repetition went</p></div>
                {s.reps.length ? <div className="overflow-x-auto"><table className="data-table !min-w-[420px]"><thead><tr><th>Rep</th>{s.reps.some(r => r.accuracy !== undefined) && <th>Accuracy</th>}{s.reps.some(r => r.peakAngle !== undefined) && <><th>Peak angle</th><th>Held</th><th>Time</th></>}{s.reps.some(r => r.correct !== undefined) && <th>Result</th>}</tr></thead><tbody>{s.reps.map(r => <tr key={r.rep}><td className="font-semibold">{r.rep}</td>{s.reps.some(x => x.accuracy !== undefined) && <td>{r.accuracy !== undefined ? <div className="flex items-center gap-2"><div className="progress"><span style={{ width: `${Math.min(100, r.accuracy)}%` }} className={r.accuracy < 65 ? "low" : ""} /></div><b>{Math.round(r.accuracy)}%</b></div> : "—"}</td>}{s.reps.some(x => x.peakAngle !== undefined) && <><td>{r.peakAngle !== undefined ? `${r.peakAngle}°` : "—"}</td><td>{r.heldSec !== undefined ? `${r.heldSec}s` : "—"}</td><td>{r.durationSec !== undefined ? `${r.durationSec}s` : "—"}</td></>}{s.reps.some(x => x.correct !== undefined) && <td>{r.correct === undefined ? "—" : r.correct ? <Status text="Correct" tone="green" /> : <Status text={issueText[r.issue || ""] || "Incorrect"} tone="red" />}</td>}</tr>)}</tbody></table></div> : <Empty text="No rep details saved for this session." />}
            </section>
            <div className="space-y-4">
                <section className="card p-5 md:p-6"><h2 className="section-title">Corrections given by the app</h2><div className="mt-4 space-y-3">{s.correctionLog.length ? s.correctionLog.map((c, i) => <div key={i} className="observation warning"><Icon name="message" size={16} /><div><p>{c.message}</p><span>At {c.atSec}s · {issueText[c.type] || c.type}</span></div></div>) : <p className="text-xs text-slate-400">No corrections saved for this session.</p>}</div></section>
                <section className="card p-5 md:p-6"><h2 className="section-title">Physio review</h2><textarea className="textarea" value={note} onChange={e => { setNote(e.target.value); setSaved(""); }} placeholder="e.g. Good control. Increase hold to 3s next week." />
                    <div className="flex gap-2 mt-3 flex-wrap"><button onClick={() => review(true)} className="primary-btn"><Icon name="check" size={15} /> Save & mark reviewed</button><button onClick={() => review(false)} className="secondary-btn">Save note only</button></div>
                    {saved && <p className="mt-2 text-[11px] font-semibold text-[#34776f]">{saved}</p>}
                </section>
            </div>
        </div>
    </Page>;
}

/* ==================== pages/AssignExercises ==================== */

function AssignExercises() {
    const { rxPatient: patientId, setRxPatient: setPatientId, rxExercise: exerciseId, setRxExercise: setExerciseId, openExercise: onPreview } = useNav();
    const { patients, exercises } = useStore();
    const p = patients.find(x => x.id === patientId) || patients[0];
    const ex = exercises.find(e => e.id === exerciseId);
    const today = new Date().toISOString().slice(0, 10);
    const [f, setF] = useState({ daysPerWeek: "", setsPerDay: "", targetReps: "", angleMin: "", angleMax: "", reminderTime: "", notes: "", startDate: today, endDate: "", replace: true });
    const [msg, setMsg] = useState("");
    const save = async () => {
        if (!p || !ex) return setMsg("Choose a patient and an exercise.");
        if ([f.targetReps, f.setsPerDay, f.daysPerWeek].some(v => !(Number(v) > 0))) return setMsg("Fill in reps per set, sets per day and days per week.");
        try {
            const result = await createAssignment(p.id, ex, {
                daysPerWeek: Number(f.daysPerWeek), setsPerDay: Number(f.setsPerDay), targetReps: Number(f.targetReps),
                targetAngleMin: f.angleMin === "" ? null : Number(f.angleMin), targetAngleMax: f.angleMax === "" ? null : Number(f.angleMax),
                reminderTime: f.reminderTime, notes: f.notes, startDate: new Date(f.startDate), endDate: f.endDate ? new Date(f.endDate) : null, source: "manual",
            }, f.replace ? p.assignments.map(a => a.id) : []);
            setMsg(result === "updated" ? `Updated. ${p.name} already had ${ex.name}, so its settings were changed instead of adding it twice.` : `Saved. ${ex.name} is now in ${p.name}'s app.`);
        } catch (e) { setMsg((e as Error).message); }
    };
    return <Page><PageIntro title="Assign exercises" sub="Saved to patients/{id}/assignments. The patient's app picks it up straight away." />
        <section className="card overflow-hidden mb-4"><div className="p-5 md:p-6"><div className="ai-heading"><span><Icon name="spark" size={15} /> AI-suggested next exercises</span></div><p className="section-sub mt-2">When a patient scores {AI_THRESHOLD}%+ accuracy over {AI_MIN_SESSIONS} sessions of an exercise, MoveKaki suggests its next step. You approve each one.</p></div><SuggestionList /></section>
        {!patients.length ? <div className="card"><Empty text="Add a patient first." /></div> :
            <div className="grid xl:grid-cols-[1fr_.62fr] gap-4">
                <section className="card p-6">
                    <div className="grid sm:grid-cols-2 gap-4"><label className="field-label">Patient<select className="input" value={p?.id} onChange={e => { setPatientId(e.target.value); setMsg(""); }}>{patients.map(x => <option key={x.id} value={x.id}>{x.name}</option>)}</select></label>
                        <label className="field-label">Exercise<select className="input" value={exerciseId} onChange={e => { setExerciseId(e.target.value); setMsg(""); }}><option value="">Choose from the library…</option>{exercises.filter(isPlayable).map(e => <option key={e.id} value={e.id}>{e.name}</option>)}</select></label></div>
                    {ex && <p className="mt-3 text-[11px] text-slate-500">{ex.description} · checks {ex.detection.angles[0]?.name || "—"} angle, target {ex.detection.angles[0]?.targetMin}–{ex.detection.angles[0]?.targetMax}° · <button type="button" onClick={() => onPreview(ex.id)} className="font-semibold text-[#34776f]">Watch demo</button></p>}
                    <div className="grid grid-cols-3 gap-3 mt-4">{([["targetReps", "Reps per set"], ["setsPerDay", "Sets per day"], ["daysPerWeek", "Days per week"]] as const).map(([k, l]) => <label key={k} className="field-label">{l}<input className="input" type="number" value={f[k]} onChange={e => setF({ ...f, [k]: e.target.value })} /></label>)}</div>
                    <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 mt-4"><label className="field-label">Start date<input className="input" type="date" value={f.startDate} onChange={e => setF({ ...f, startDate: e.target.value })} /></label><label className="field-label">End date<input className="input" type="date" value={f.endDate} onChange={e => setF({ ...f, endDate: e.target.value })} /></label><label className="field-label">Reminder<input className="input" type="time" value={f.reminderTime} onChange={e => setF({ ...f, reminderTime: e.target.value })} /></label><div /></div>
                    <p className="field-label mt-4">Custom target angle for this patient (optional)</p>
                    <div className="grid grid-cols-2 gap-3"><input className="input !mt-1" type="number" placeholder={`Min (default ${ex?.detection.angles[0]?.targetMin ?? "—"})`} value={f.angleMin} onChange={e => setF({ ...f, angleMin: e.target.value })} /><input className="input !mt-1" type="number" placeholder={`Max (default ${ex?.detection.angles[0]?.targetMax ?? "—"})`} value={f.angleMax} onChange={e => setF({ ...f, angleMax: e.target.value })} /></div>
                    <label className="field-label mt-4">Notes for the patient<textarea className="textarea" value={f.notes} onChange={e => setF({ ...f, notes: e.target.value })} placeholder="e.g. Go slowly, stop if it hurts." /></label>
                    {p && p.assignments.length > 0 && <label className="flex items-center gap-2.5 mt-4 text-[11px] font-semibold text-slate-600"><input type="checkbox" checked={f.replace} onChange={e => setF({ ...f, replace: e.target.checked })} className="accent-[#31766f]" /> Replace current exercise ({p.exercise})</label>}
                </section>
                <aside><section className="card p-6"><h2 className="section-title">Summary</h2>
                    <div className="summary-list"><div><span>Patient</span><b>{p?.name}</b></div><div><span>Currently doing</span><b>{p?.exercise}</b></div><div><span>New exercise</span><b>{ex?.name || "—"}</b></div><div><span>Volume</span><b>{f.targetReps} reps × {f.setsPerDay} · {f.daysPerWeek} days/week</b></div></div>
                    <button onClick={save} className="primary-btn w-full justify-center">Save & send to app</button>
                    {msg && <p className="mt-3 text-[11px] font-semibold text-[#34776f]">{msg}</p>}
                </section></aside>
            </div>}
    </Page>;
}

/* ==================== pages/ExerciseLibrary ==================== */

function ExerciseLibrary() {
    const { exercises } = useStore();
    const { openExercise, editExercise } = useNav();
    const createExercise = () => editExercise("");
    const ready = exercises.filter(isPlayable);
    const notReady = exercises.filter(e => !isPlayable(e));
    return <Page><PageIntro title="Exercise library" sub="Only exercises the MoveKaki app can run and check with YOLO are shown. Click one to watch the demo before assigning it." action={<button onClick={createExercise} className="secondary-btn"><Icon name="plus" size={16} /> Create exercise</button>} />
        {ready.length ? <div className="grid sm:grid-cols-2 xl:grid-cols-3 gap-4">{ready.map((e, i) => { const r = e.detection.angles[0]; return <button key={e.id} onClick={() => openExercise(e.id)} className="card overflow-hidden text-left hover:shadow-md transition"><div className={`library-visual v${i % 6} !h-[150px]`}><MiniFigure ex={e} /></div><div className="p-5"><p className="text-sm font-semibold text-slate-800">{e.name}</p><p className="text-[10px] text-slate-400 mt-1">{e.bodyPart} · {e.level} · {e.steps.length} steps</p><p className="text-[11px] text-slate-500 mt-2">{r ? `${r.name} angle ${r.startMin}–${r.startMax}° → ${r.targetMin}–${r.targetMax}°` : "No checking rule"}</p><div className="flex gap-2 mt-4 flex-wrap"><Status text={TUNED_EXERCISES.includes(e.id) ? "Tuned in the app" : "Works in the app"} tone="green" />{e.multiplayer && <Status text="Multiplayer" tone="blue" />}<Status text="Watch demo" tone="amber" /></div></div></button>; })}</div>
            : <div className="card"><Empty text="No exercises are marked as working in the app yet. Open one below, click Edit and tick 'Works in the MoveKaki app'." /></div>}
        {notReady.length > 0 && <details className="card mt-4 overflow-hidden" open={!ready.length}><summary className="p-5 text-xs font-semibold text-slate-500 cursor-pointer">The app can't play these yet ({notReady.length}) · hidden from Assign exercises</summary>
            {notReady.map(e => <button key={e.id} onClick={() => openExercise(e.id)} className="session-row w-full text-left"><div className="play-sm"><Icon name="activity" size={14} /></div><div className="flex-1"><p className="text-xs font-semibold text-slate-700">{e.name}</p><p className="text-[10px] text-slate-400">{e.bodyPart} · {e.level}{!e.active ? " · hidden" : ""}</p></div><Status text={whyNotPlayable(e)} tone="amber" /><Icon name="chevron" size={15} className="text-slate-300" /></button>)}
        </details>}
    </Page>;
}

/* ==================== pages/ExerciseDetail ==================== */

function ExerciseDetail() {
    const { exercises } = useStore();
    const { exerciseId, go, editExercise, assign, rxPatient } = useNav();
    const onEdit = () => editExercise(exerciseId);
    const onAssign = (id: string) => assign(rxPatient, id);
    const ex = exercises.find(e => e.id === exerciseId);
    const [speaking, setSpeaking] = useState(false);
    useEffect(() => () => { window.speechSynthesis?.cancel(); }, []);
    if (!ex) return <Page><button onClick={() => go("library")} className="back-link">‹ Back to library</button><div className="card"><Empty text="This exercise is no longer in the database." /></div></Page>;
    const r = ex.detection.angles[0];
    const next = exercises.find(e => e.id === ex.nextExerciseId);
    const speak = () => {
        const synth = window.speechSynthesis;
        if (!synth) return;
        if (speaking) { synth.cancel(); setSpeaking(false); return; }
        synth.cancel();
        const lines = [...ex.steps.map(s => s.voice || s.text), ex.safetyNotes].filter(Boolean);
        lines.forEach((t, i) => { const u = new SpeechSynthesisUtterance(t); u.rate = 0.9; if (i === lines.length - 1) u.onend = () => setSpeaking(false); synth.speak(u); });
        setSpeaking(true);
    };
    return <Page>
        <button onClick={() => go("library")} className="back-link">‹ Back to library</button>
        <PageIntro title={ex.name} sub={[ex.bodyPart, ex.level, ex.cameraView === "front" ? "phone in front of the patient" : ex.cameraView === "side" ? "phone at the patient's side" : ""].filter(Boolean).join(" · ")} action={<div className="flex gap-2 flex-wrap items-center">{isPlayable(ex) ? <Status text={TUNED_EXERCISES.includes(ex.id) ? "Tuned in the app" : "Works in the app"} tone="green" /> : <Status text={whyNotPlayable(ex)} tone="amber" />}<button onClick={onEdit} className="secondary-btn"><Icon name="edit" size={15} /> Edit</button><button disabled={!isPlayable(ex)} onClick={() => onAssign(ex.id)} className={`primary-btn ${isPlayable(ex) ? "" : "opacity-50 cursor-not-allowed"}`} title={isPlayable(ex) ? "" : whyNotPlayable(ex)}><Icon name="clipboard" size={15} /> Assign to a patient</button></div>} />
        <div className="grid xl:grid-cols-[1.15fr_.85fr] gap-4">
            <section className="card p-5 md:p-6">
                {ex.media.videoUrl && <><h2 className="section-title">Demo video</h2><div className="mt-4">{videoEmbed(ex.media.videoUrl)}</div><div className="form-divider !my-6" /></>}
                <DemoPanel ex={ex} />
            </section>
            <div className="space-y-4">
                <section className="card p-5 md:p-6">
                    <div className="flex justify-between items-start gap-3"><div><h2 className="section-title">Steps the patient hears</h2><p className="section-sub">Read aloud by the app</p></div><button onClick={speak} className="secondary-btn !py-2"><Icon name={speaking ? "x" : "message"} size={14} /> {speaking ? "Stop" : "Hear it"}</button></div>
                    <StepList ex={ex} />
                    {ex.safetyNotes && <div className="observation warning mt-4"><Icon name="warning" size={16} /><div><p>Safety</p><span>{ex.safetyNotes}</span></div></div>}
                    {ex.equipment.length > 0 && <p className="mt-3 text-[11px] text-slate-500">Equipment: {ex.equipment.join(", ")}</p>}
                </section>
                <section className="card p-5 md:p-6"><h2 className="section-title">How the app checks it</h2><p className="section-sub">YOLO pose detection measures this angle every frame</p>
                    {r ? <div className="summary-list !mb-0">
                        <div><span>Joint angle</span><b>{r.name}: {r.keypoints.map(k => k.replace("_", " ")).join(" → ")}</b></div>
                        <div><span>Start position</span><b>{r.startMin}–{r.startMax}°</b></div>
                        <div><span>Correct rep reaches</span><b>{r.targetMin}–{r.targetMax}°</b></div>
                        <div><span>Hold at target</span><b>{ex.detection.holdSeconds ? `${ex.detection.holdSeconds}s` : "No hold"}</b></div>
                        <div><span>Time per rep</span><b>{ex.detection.tempoSeconds ? `about ${ex.detection.tempoSeconds}s` : "Any"}</b></div>
                        <div><span>Max trunk lean</span><b>{ex.detection.maxTrunkLean !== null ? `${ex.detection.maxTrunkLean}°` : "Not checked"}</b></div>
                        <div><span>Points per rep</span><b>{ex.pointsPerRep}{ex.multiplayer ? " · multiplayer" : ""}</b></div>
                        <div><span>Next exercise (AI suggestion)</span><b>{next ? next.name : "None"}</b></div>
                    </div> : <p className="mt-3 text-xs text-slate-400">No checking rule set.</p>}
                    {ex.detection.corrections.length > 0 && <><p className="meta-label mt-4 mb-2">Voice corrections</p><ul className="space-y-1.5">{ex.detection.corrections.map(c => <li key={c.when} className="text-[11px] text-slate-600"><b>{issueText[c.when] || c.when}:</b> “{c.message}”</li>)}</ul></>}
                </section>
            </div>
        </div>
    </Page>;
}

/* ==================== pages/ExerciseEditor ==================== */

const jointPresets: Record<string, { label: string; name: string; keypoints: string[]; bodyPart: string; side: string }> = {
    knee_right: { label: "Knee (right)", name: "knee", keypoints: ["right_hip", "right_knee", "right_ankle"], bodyPart: "knee", side: "right" },
    knee_left: { label: "Knee (left)", name: "knee", keypoints: ["left_hip", "left_knee", "left_ankle"], bodyPart: "knee", side: "left" },
    hip_right: { label: "Hip (right)", name: "hip", keypoints: ["right_shoulder", "right_hip", "right_knee"], bodyPart: "hip", side: "right" },
    hip_left: { label: "Hip (left)", name: "hip", keypoints: ["left_shoulder", "left_hip", "left_knee"], bodyPart: "hip", side: "left" },
    shoulder_right: { label: "Shoulder (right)", name: "shoulder", keypoints: ["right_hip", "right_shoulder", "right_elbow"], bodyPart: "shoulder", side: "right" },
    shoulder_left: { label: "Shoulder (left)", name: "shoulder", keypoints: ["left_hip", "left_shoulder", "left_elbow"], bodyPart: "shoulder", side: "left" },
    elbow_right: { label: "Elbow (right)", name: "elbow", keypoints: ["right_shoulder", "right_elbow", "right_wrist"], bodyPart: "elbow", side: "right" },
    elbow_left: { label: "Elbow (left)", name: "elbow", keypoints: ["left_shoulder", "left_elbow", "left_wrist"], bodyPart: "elbow", side: "left" },
};

const presetFor = (kp: string[]) => Object.entries(jointPresets).find(([, v]) => v.keypoints.join() === kp.join())?.[0] || "knee_right";

function ExerciseEditor() {
    const { exercises } = useStore();
    const { exerciseId, go, openExercise: onSaved } = useNav();
    const existing = exercises.find(e => e.id === exerciseId);
    const r = existing?.detection.angles[0];
    const corr = (w: string, d: string) => existing?.detection.corrections.find(c => c.when === w)?.message ?? d;
    const [f, setF] = useState({
        name: existing?.name ?? "", level: existing?.level ?? "beginner", description: existing?.description ?? "", cameraView: existing?.cameraView ?? "side",
        preset: r ? presetFor(r.keypoints) : "knee_right",
        startMin: String(r?.startMin ?? ""), startMax: String(r?.startMax ?? ""), targetMin: String(r?.targetMin ?? ""), targetMax: String(r?.targetMax ?? ""),
        holdSeconds: String(existing?.detection.holdSeconds ?? ""), tempoSeconds: String(existing?.detection.tempoSeconds ?? ""), maxTrunkLean: String(existing?.detection.maxTrunkLean ?? ""),
        steps: existing?.steps.map(s => s.text).join("\n") ?? "", safetyNotes: existing?.safetyNotes ?? "", equipment: existing?.equipment.join(", ") ?? "",
        videoUrl: existing?.media.videoUrl ?? "", cBelow: corr("angle_below_target", ""), cLean: corr("trunk_lean", ""), cFast: corr("too_fast", ""),
        nextExerciseId: existing?.nextExerciseId ?? "", multiplayer: existing?.multiplayer ?? false, pointsPerRep: String(existing?.pointsPerRep ?? ""), active: existing?.active ?? true,
    });
    const [msg, setMsg] = useState("");
    const set = (k: keyof typeof f, v: string | boolean) => { setF({ ...f, [k]: v }); setMsg(""); };
    const save = async () => {
        if (!f.name.trim()) return setMsg("Enter a name.");
        if ([f.startMin, f.startMax, f.targetMin, f.targetMax].some(v => v === "" || isNaN(Number(v)))) return setMsg("Fill in the start and target angles.");
        if (!(Number(f.pointsPerRep) >= 0) || f.pointsPerRep === "") return setMsg("Fill in points per rep.");
        const id = existing?.id || slug(f.name);
        if (!existing && exercises.some(e => e.id === id)) return setMsg("An exercise with this name already exists.");
        const preset = jointPresets[f.preset];
        const n = (s: string) => (s === "" ? null : Number(s));
        try {
            await saveExercise(id, {
                name: f.name.trim(), bodyPart: preset.bodyPart, level: f.level, description: f.description, cameraView: f.cameraView,
                steps: f.steps.split("\n").map(s => s.trim()).filter(Boolean).map((t, i) => ({ order: i + 1, text: t, voice: t })),
                safetyNotes: f.safetyNotes, equipment: f.equipment.split(",").map(s => s.trim()).filter(Boolean),
                media: { videoUrl: f.videoUrl.trim() || null, thumbnailUrl: existing?.media.thumbnailUrl ?? null },
                detection: {
                    side: preset.side, countsReps: true,
                    angles: [{ name: preset.name, keypoints: preset.keypoints, startMin: Number(f.startMin), startMax: Number(f.startMax), targetMin: Number(f.targetMin), targetMax: Number(f.targetMax) }],
                    holdSeconds: n(f.holdSeconds), tempoSeconds: n(f.tempoSeconds), maxTrunkLean: n(f.maxTrunkLean),
                    corrections: [{ when: "angle_below_target", message: f.cBelow }, { when: "trunk_lean", message: f.cLean }, { when: "too_fast", message: f.cFast }].filter(c => c.message.trim()),
                },
                nextExerciseId: f.nextExerciseId || null, multiplayer: f.multiplayer, pointsPerRep: Number(f.pointsPerRep), active: f.active,
            }, !existing);
            onSaved(id);
        } catch (e) { setMsg((e as Error).message); }
    };
    const field = (k: keyof typeof f, label: string, type = "text") => <label className="field-label">{label}<input className="input" type={type} value={String(f[k])} onChange={e => set(k, e.target.value)} /></label>;
    return <Page>
        <button onClick={() => go(existing ? "exerciseView" : "library")} className="back-link">‹ Back</button>
        <PageIntro title={existing ? `Edit: ${existing.name}` : "Create exercise"} sub={`Saved to exercises/${existing?.id || (f.name ? slug(f.name) : "…")}. The app reads these rules to guide and check the exercise.`} />
        <div className="grid xl:grid-cols-2 gap-4">
            <section className="card p-6 space-y-4">
                <h2 className="section-title">About the exercise</h2>
                {field("name", "Name")}
                <div className="grid grid-cols-2 gap-3"><label className="field-label">Level<select className="input" value={f.level} onChange={e => set("level", e.target.value)}><option value="beginner">Beginner</option><option value="intermediate">Intermediate</option><option value="advanced">Advanced</option></select></label><label className="field-label">Camera position<select className="input" value={f.cameraView} onChange={e => set("cameraView", e.target.value)}><option value="side">Side view</option><option value="front">Front view</option></select></label></div>
                <label className="field-label">Description<textarea className="textarea" value={f.description} onChange={e => set("description", e.target.value)} /></label>
                <label className="field-label">Steps (one per line, read aloud in the app)<textarea className="textarea !min-h-[110px]" value={f.steps} onChange={e => set("steps", e.target.value)} placeholder={"Sit tall with your back against the chair.\nSlowly straighten your knee.\nHold, then lower slowly."} /></label>
                {field("safetyNotes", "Safety notes")}
                <div className="grid grid-cols-2 gap-3">{field("equipment", "Equipment (comma separated)")}{field("videoUrl", "Demo video link (optional)")}</div>
            </section>
            <section className="card p-6 space-y-4">
                <h2 className="section-title">AI checking rules</h2>
                <label className="field-label">Joint to measure<select className="input" value={f.preset} onChange={e => set("preset", e.target.value)}>{Object.entries(jointPresets).map(([k, v]) => <option key={k} value={k}>{v.label}: {v.keypoints.join(" → ")}</option>)}</select></label>
                <div className="grid grid-cols-2 gap-3">{field("startMin", "Start angle min (°)", "number")}{field("startMax", "Start angle max (°)", "number")}{field("targetMin", "Target angle min (°)", "number")}{field("targetMax", "Target angle max (°)", "number")}</div>
                <div className="grid grid-cols-3 gap-3">{field("holdSeconds", "Hold (s)", "number")}{field("tempoSeconds", "Time per rep (s)", "number")}{field("maxTrunkLean", "Max trunk lean (°)", "number")}</div>
                <p className="field-label">Voice corrections</p>
                <div className="space-y-2">{field("cBelow", "When the target isn't reached")}{field("cLean", "When the trunk leans")}{field("cFast", "When moving too fast")}</div>
                <div className="grid grid-cols-2 gap-3"><label className="field-label">Next exercise (for AI suggestions)<select className="input" value={f.nextExerciseId} onChange={e => set("nextExerciseId", e.target.value)}><option value="">None</option>{exercises.filter(e => e.id !== existing?.id).map(e => <option key={e.id} value={e.id}>{e.name}</option>)}</select></label>{field("pointsPerRep", "Points per rep", "number")}</div>
                <div className="flex gap-5 flex-wrap text-[11px] font-semibold text-slate-600"><label className="flex items-center gap-2"><input type="checkbox" checked={f.multiplayer} onChange={e => set("multiplayer", e.target.checked)} className="accent-[#31766f]" /> Can be played with family</label><label className="flex items-center gap-2"><input type="checkbox" checked={f.active} onChange={e => set("active", e.target.checked)} className="accent-[#31766f]" /> Show in library</label></div>
                {(() => {
                    const pr = jointPresets[f.preset]; const draft: Exercise = { ...(existing ?? ({} as Exercise)), active: f.active, detection: { ...(existing?.detection ?? ({} as Exercise["detection"])), countsReps: true, angles: pr ? [{ name: pr.name, keypoints: pr.keypoints, startMin: Number(f.startMin), startMax: Number(f.startMax), targetMin: Number(f.targetMin), targetMax: Number(f.targetMax) }] : [] } }; const ok = [f.startMin, f.startMax, f.targetMin, f.targetMax].every(v => v !== "") && isPlayable(draft);
                    return <div className={`rounded-lg border p-3 text-[11px] ${ok ? "border-[#d9ebe7] bg-[#f3f9f7] text-[#2e726b]" : "border-[#f3dfbd] bg-[#fff8eb] text-[#846637]"}`}><b>{ok ? "The app can play this exercise" : "The app can't play this yet"}</b><br />{ok ? "It will appear in the library and in Assign exercises." : [f.startMin, f.startMax, f.targetMin, f.targetMax].some(v => v === "") ? "Fill in the start and target angles." : whyNotPlayable(draft)}</div>;
                })()}
                <button onClick={save} className="primary-btn w-full justify-center">{existing ? "Save changes" : "Create exercise"}</button>
                {msg && <p className="text-[11px] font-semibold text-[#34776f]">{msg}</p>}
            </section>
        </div>
    </Page>;
}

/* ==================== pages/Analytics ==================== */

function Analytics() {
    const { patients, sessions, exercises, assignments } = useStore();
    const series = dailySeries(sessions);
    const totalSessions = sessions.length;
    const reps = sessions.reduce((n, s) => n + s.totalReps, 0), correct = sessions.reduce((n, s) => n + s.correctReps, 0);
    const minutes = Math.round(sessions.reduce((n, s) => n + s.durationSec, 0) / 60);
    const byExercise = exercises.map(e => { const ps = patients.filter(p => assignments.some(a => a.active && a.patientId === p.id && a.exerciseId === e.id) && p.accuracy !== null); return [e.name, avg(ps.map(p => p.accuracy!)), ps.length] as const; }).filter(x => x[2] > 0);
    return <Page><PageIntro title="Exercise analytics" sub="Across all patients, calculated live from every exercise session." />
        <div className="grid grid-cols-2 lg:grid-cols-4 gap-3.5 mb-4"><StatCard label="Sessions recorded" value={String(totalSessions)} detail="all time" icon="check" /><StatCard label="Average adherence" value={pct(avg(patients.flatMap(p => (p.adherence === null ? [] : [p.adherence]))))} detail="7 days" icon="calendar" tone="blue" /><StatCard label="Average accuracy" value={pct(accuracyOf(sessions))} detail={`${reps} reps in total`} icon="spark" /><StatCard label="Active minutes" value={String(minutes)} detail="all time" icon="clock" tone="amber" /></div>
        <div className="grid xl:grid-cols-[1.4fr_.8fr] gap-4"><section className="card p-6"><h2 className="section-title">Average accuracy by day</h2><p className="section-sub">Last 14 days</p><div className="mt-6"><LineChart id="analytics-chart" values={series.map(s => s.accuracy)} labels={series.map(s => s.label)} /></div></section>
            <section className="card p-6"><h2 className="section-title">Accuracy by exercise</h2><p className="section-sub">Average 7-day accuracy of patients doing each exercise</p><div className="mt-6 space-y-5">{byExercise.length ? byExercise.map(([n, v, c]) => <div key={n}><div className="flex justify-between text-[11px] mb-2"><span className="font-medium text-slate-600">{n} <span className="text-slate-400">({c})</span></span><b>{v}%</b></div><div className="progress !w-full"><span style={{ width: `${v}%` }} className={(v ?? 0) < 70 ? "low" : ""} /></div></div>) : <p className="text-xs text-slate-400">No accuracy data yet.</p>}</div></section></div>
    </Page>;
}

/* ==================== pages/Research ==================== */

function Research() {
    const { openPatient } = useNav();
    const { patients, sessions, eq } = useStore();
    const daily = dailyRows(sessions);
    const [anon, setAnon] = useState(true);
    const label = (pid: string) => { const i = patients.findIndex(p => p.id === pid); return anon ? `P${String(i + 1).padStart(3, "0")}` : patients[i]?.name || pid; };
    const withEq = patients.filter(p => p.eqBaseline && p.eqLatest);
    const exportPatients = () => downloadBlob(toCSV([["patient", "age", "gender", "condition", "exercises", "adherence7d", "accuracy7d", "sessionsCompleted", "points", "streak", "eq_index_baseline", "eq_index_latest"], ...patients.map(p => [label(p.id), p.age || null, p.gender, p.program, p.exercise, p.adherence, p.accuracy, p.sessionsCompleted, p.points, p.streak, p.eqBaseline?.index ?? null, p.eqLatest?.index ?? null])]), "text/csv", "movekaki_patients.csv");
    const exportDaily = () => downloadBlob(toCSV([["patient", "date", "sessions", "totalReps", "correctReps", "accuracy", "activeMinutes", "points"], ...daily.map(d => [label(d.patientId), d.date, d.sessions, d.totalReps, d.correctReps, d.accuracy, d.minutes, d.points])]), "text/csv", "movekaki_daily.csv");
    const exportEq = () => downloadBlob(toCSV([["patient", "filledAt", "mobility", "selfCare", "usualActivities", "pain", "anxiety", "healthState", "vas", "index", "valueSet"], ...eq.map(e => [label(e.patientId), e.date ? dayKey(e.date) : "", e.mobility, e.selfCare, e.usualActivities, e.pain, e.anxiety, e.healthState, e.vas, e.index, e.valueSet])]), "text/csv", "movekaki_eq5d.csv");
    const exportSessions = () => downloadBlob(toCSV([["patient", "session", "exercise", "started_at", "ended_at", "duration_sec", "reps", "target_reps", "completed", "average_accuracy", "rep_accuracies", "max_angle", "target_angle", "score", "score_form", "score_reps", "score_range", "assignment_id", "reviewed_by_physio"],
    ...sessions.slice().reverse().map(s => [label(s.patientId), s.id, s.exerciseId, s.startedAt?.toISOString() ?? "", s.endedAt?.toISOString() ?? "", s.durationSec, s.totalReps, s.targetReps, s.completed, s.accuracy, s.repAccuracies.join(" "), s.maxAngle, s.targetAngle, s.score, s.scoreBreakdown?.form ?? null, s.scoreBreakdown?.reps ?? null, s.scoreBreakdown?.range ?? null, s.assignmentId || null, s.reviewed])]), "text/csv", "movekaki_sessions.csv");
    return <Page><PageIntro title="Research & export" sub="Export data to CSV (Excel, SPSS, R, Python), compare EQ-5D scores and download graphs." />
        <div className="grid xl:grid-cols-[.8fr_1.2fr] gap-4">
            <section className="card p-6"><h2 className="section-title">CSV export</h2><label className="flex items-center gap-2.5 mt-4 text-[11px] font-semibold text-slate-600"><input type="checkbox" checked={anon} onChange={e => setAnon(e.target.checked)} className="accent-[#31766f]" /> Anonymise patients (P001, P002…)</label>
                <div className="mt-5 space-y-2">
                    <button onClick={exportPatients} className="secondary-btn w-full justify-between">Patient summary <span className="text-slate-400">{patients.length} rows</span></button>
                    <button onClick={exportSessions} className="secondary-btn w-full justify-between">All exercise sessions <span className="text-slate-400">{sessions.length} rows</span></button>
                    <button onClick={exportDaily} className="secondary-btn w-full justify-between">Daily summaries <span className="text-slate-400">{daily.length} rows</span></button>
                    <button onClick={exportEq} className="secondary-btn w-full justify-between">EQ-5D scores <span className="text-slate-400">{eq.length} rows</span></button>
                </div>
            </section>
            <section className="card p-6"><div className="flex justify-between items-start gap-3 flex-wrap"><div><h2 className="section-title">EQ-5D comparison</h2><p className="section-sub">{withEq.length} patient(s) with baseline and follow-up</p></div><ExportButtons id="eq5d-chart" name="movekaki_eq5d" /></div><div className="mt-4"><EQ5DChart id="eq5d-chart" list={withEq} /></div></section>
        </div>
        <section className="card mt-4 overflow-hidden"><div className="p-5 md:p-6"><h2 className="section-title">EQ-5D change per patient</h2><p className="section-sub">First form compared with the latest form · click a patient to open their forms</p></div>
            {(() => {
                const rowsP = patients.map(p => { const fs = eq.filter(e => e.patientId === p.id).sort((a, b) => (a.date?.getTime() ?? 0) - (b.date?.getTime() ?? 0)); return { p, fs }; }).filter(r => r.fs.length > 0);
                return rowsP.length ? <div className="overflow-x-auto"><table className="data-table !min-w-[760px]"><thead><tr><th>Patient</th><th>Forms</th><th>First</th><th>Latest</th><th>Index first → latest</th><th>Index change</th><th>VAS first → latest</th><th>VAS change</th></tr></thead>
                    <tbody>{rowsP.map(({ p, fs }) => { const a = fs[0], z = fs[fs.length - 1]; const ci = eqChange(a.index, z.index, true, 3), cv = eqChange(a.vas, z.vas, true); return <tr key={p.id} onClick={() => openPatient(p.id)} className="cursor-pointer"><td className="font-semibold">{label(p.id)}</td><td>{fs.length}</td><td>{a.date ? fmtShort(a.date) : "—"}</td><td>{fs.length > 1 && z.date ? fmtShort(z.date) : "—"}</td><td>{fmtIndex(a.index)} → {fs.length > 1 ? fmtIndex(z.index) : "—"}</td><td>{fs.length > 1 ? <Status text={ci.text} tone={ci.tone} /> : "—"}</td><td>{a.vas} → {fs.length > 1 ? z.vas : "—"}</td><td>{fs.length > 1 ? <Status text={cv.text} tone={cv.tone} /> : "—"}</td></tr>; })}</tbody></table></div>
                    : <Empty text="No EQ-5D forms yet." />;
            })()}
        </section>
        <section className="card mt-4 overflow-hidden"><div className="p-5 md:p-6"><h2 className="section-title">EQ-5D records</h2></div>
            {eq.length ? <div className="overflow-x-auto"><table className="data-table !min-w-[760px]"><thead><tr><th>Patient</th><th>Filled in</th><th>Health state</th><th>Mobility</th><th>Self-care</th><th>Activities</th><th>Pain</th><th>Anxiety</th><th>VAS</th><th>Index</th></tr></thead><tbody>{eq.map(e => <tr key={e.patientId + e.id}><td className="font-semibold">{label(e.patientId)}</td><td>{e.date ? fmtShort(e.date) : "—"}</td><td>{e.healthState}</td><td>{e.mobility}</td><td>{e.selfCare}</td><td>{e.usualActivities}</td><td>{e.pain}</td><td>{e.anxiety}</td><td>{e.vas}</td><td><b>{e.index !== null ? e.index.toFixed(3) : "—"}</b></td></tr>)}</tbody></table></div> : <Empty text="No EQ-5D records yet." />}
        </section>
    </Page>;
}

/* ==================== pages/Messages ==================== */

/* Messages are the one thing loaded per conversation (only the open chat), to keep the website fast. */
function Messages() {
    const { patients } = useStore();
    const { selectedId: initialId } = useNav();
    const [sel, setSel] = useState(initialId || patients[0]?.id || "");
    const [msgs, setMsgs] = useState<Message[]>([]);
    const [text, setText] = useState("");
    useEffect(() => { if (!sel) return; return onSnapshot(query(collection(db, "patients", sel, "messages"), orderBy("createdAt")), snap => setMsgs(snap.docs.map(d => ({ id: d.id, from: str(d.data().from), text: str(d.data().text), createdAt: toDate(d.data().createdAt) })))); }, [sel]);
    const p = patients.find(x => x.id === sel);
    const send = async () => { if (!text.trim() || !sel) return; await sendMessage(sel, text); setText(""); };
    return <Page><PageIntro title="Messages" sub="Saved to patients/{id}/messages. Shown in the patient's app." />
        <div className="card h-[620px] grid md:grid-cols-[300px_1fr] overflow-hidden">
            <aside className="border-r border-slate-100 overflow-auto">{patients.map(x => <button key={x.id} onClick={() => setSel(x.id)} className={`message-contact ${x.id === sel ? "active" : ""}`}><div className={`avatar avatar-${x.tone}`}>{x.initials}</div><div className="flex-1 min-w-0 text-left"><b>{x.name}</b><p className="truncate">{x.program}</p></div></button>)}</aside>
            <section className="flex flex-col min-h-0"><div className="h-[64px] border-b border-slate-100 p-4 flex items-center gap-3">{p && <><div className={`avatar avatar-${p.tone}`}>{p.initials}</div><p className="text-xs font-semibold">{p.name}</p></>}</div>
                <div className="flex-1 bg-[#f8faf9] p-6 overflow-auto flex flex-col">{msgs.length ? msgs.map(m => <div key={m.id} className={`bubble ${m.from === "physio" ? "clinician" : "patient"}`}>{m.text}<span>{m.createdAt ? fmtRelative(m.createdAt) : "Sending…"}</span></div>) : <Empty text="No messages yet." />}</div>
                <div className="p-4 border-t border-slate-100"><form className="compose" onSubmit={e => { e.preventDefault(); send(); }}><input value={text} onChange={e => setText(e.target.value)} placeholder="Write a message…" /><button className="send"><Icon name="arrow" size={17} /></button></form></div>
            </section>
        </div>
    </Page>;
}

/* ==================== pages/Alerts ==================== */

function Alerts() {
    const { patients } = useStore();
    const { openPatient } = useNav();
    const alerts = patients.filter(p => ["Low adherence", "Needs attention", "Not started"].includes(p.status));
    const reason = (p: Patient) => p.status === "Not started" ? (p.linked ? "Has not started their exercises" : `App not linked yet (code ${p.linkCode})`) : p.status === "Low adherence" ? "Not exercising regularly" : "Low exercise accuracy";
    return <Page><PageIntro title="Alerts" sub="Patients whose data may need your review. Alerts are not a diagnosis." />
        <div className="card overflow-hidden">{alerts.length ? alerts.map(p => <div key={p.id} className="alert-row"><div className={`alert-edge ${p.status === "Low adherence" ? "high" : ""}`} /><div className={`avatar avatar-${p.tone}`}>{p.initials}</div><div className="flex-1 min-w-0"><div className="flex items-center gap-2 flex-wrap"><p className="text-xs font-semibold text-slate-800">{p.name}</p><Status text={p.status} tone={toneFor(p.status)} /></div><p className="mt-1.5 text-sm font-semibold text-[#334a53]">{reason(p)}</p><p className="mt-1 text-[11px] text-slate-400">Adherence {pct(p.adherence)} · Accuracy {pct(p.accuracy)} · Last session: {p.last}</p></div><button onClick={() => openPatient(p.id)} className="secondary-btn self-center">Review patient</button></div>) : <Empty text="No alerts. Everyone is on track." />}</div>
    </Page>;
}

/* ==================== pages/Settings ==================== */

function Settings() {
    const { patients, exercises, sessions, dbState, dbError } = useStore();
    return <Page><PageIntro title="Settings" sub="Database connection." /><div className="card max-w-3xl p-6">
        <div className="flex items-center gap-4"><div className="stat-icon teal"><Icon name="sync" /></div><div className="flex-1"><p className="text-sm font-semibold text-slate-700">Firebase project: {import.meta.env.VITE_FIREBASE_PROJECT_ID}</p><p className="text-[11px] text-slate-400">{dbState === "live" ? `Connected · ${patients.length} patients · ${exercises.length} exercises · ${sessions.length} sessions` : dbState === "loading" ? "Connecting…" : `Error: ${dbError}`}</p></div><Status text={dbState === "live" ? "Live" : dbState} tone={dbState === "live" ? "green" : "red"} /></div>
        <div className="mt-5 pt-5 border-t border-slate-100 text-[11px] text-slate-500 space-y-1"><p>Physio ID used for new patients and assignments: <b>{PHYSIO_ID}</b> (change at the top of App.tsx until login is added).</p><p>AI suggestions: accuracy ≥ {AI_THRESHOLD}% over at least {AI_MIN_SESSIONS} sessions of the same exercise (last 14 days). Every number on the website is calculated live from the sessions collection.</p></div>
    </div></Page>;
}

/* ==================== App ==================== */

/* MoveKaki physiotherapist website
   - data/store.tsx   live connection to Firestore (the single source of truth)
   - data/ts  every write to Firestore
   - data/derive.ts   all calculated numbers (adherence, accuracy, streaks, charts)
   - nav.tsx          which page is open
   - pages/           one file per page
   - ui/, layout/     shared building blocks */

const titles: Record<View, string> = {
    overview: "Overview", patients: "Patients", patient: "Patient profile", session: "Session results",
    analytics: "Exercise analytics", research: "Research & export", library: "Exercise library", exercise: "Edit exercise",
    exerciseView: "Exercise demo", prescriptions: "Assign exercises", messages: "Messages", alerts: "Alerts", settings: "Settings",
};

function Dashboard({ onLogout }: { onLogout: () => void }) {
    const { patients, suggestions, dbState, dbError } = useStore();
    const { view, go, selectedId, exerciseId } = useNav();
    const [mobileOpen, setMobileOpen] = useState(false);
    const selected = patients.find(p => p.id === selectedId);
    const badges = {
        prescriptions: suggestions.filter(s => s.status === "pending").length,
        alerts: patients.filter(p => ["Low adherence", "Needs attention", "Not started"].includes(p.status)).length,
    };
    const missing = <Page><button onClick={() => go("patients")} className="back-link">‹ Back to patients</button><div className="card"><Empty text="This patient is no longer in the database." /></div></Page>;
    return <div className="min-h-screen bg-[#f4f7f6] lg:grid lg:grid-cols-[248px_1fr]">
        <Sidebar active={view} go={go} onLogout={onLogout} mobileOpen={mobileOpen} setMobileOpen={setMobileOpen} badges={badges} />
        <div className="min-w-0">
            <Header title={titles[view]} setMobileOpen={setMobileOpen} go={go} dbState={dbState} />
            {dbState === "error" && <div className="m-5 md:m-8 mb-0 attention-banner"><div className="stat-icon red"><Icon name="warning" /></div><div><p className="text-sm font-semibold text-[#793f36]">Can't read from Firebase</p><p className="text-xs text-[#946158]">{dbError}</p></div></div>}
            {view === "overview" && <Overview />}
            {view === "patients" && <PatientDirectory />}
            {view === "patient" && (selected ? <PatientProfile p={selected} /> : missing)}
            {view === "session" && (selected ? <SessionResults p={selected} /> : missing)}
            {view === "prescriptions" && <AssignExercises />}
            {view === "library" && <ExerciseLibrary />}
            {view === "exerciseView" && <ExerciseDetail />}
            {view === "exercise" && <ExerciseEditor key={exerciseId || "new"} />}
            {view === "analytics" && <Analytics />}
            {view === "research" && <Research />}
            {view === "messages" && <Messages />}
            {view === "alerts" && <Alerts />}
            {view === "settings" && <Settings />}
        </div>
    </div>;
}

export default function App() {
    const [loggedIn, setLoggedIn] = useState(false);
    if (!loggedIn) return <Login onLogin={() => setLoggedIn(true)} />;
    return <DataProvider><NavProvider><Dashboard onLogout={() => setLoggedIn(false)} /></NavProvider></DataProvider>;
}