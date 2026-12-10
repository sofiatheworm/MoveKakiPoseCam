/* Firebase connection for the MoveKaki website.
   Values come from .env.local (never commit that file). */
import { initializeApp } from "firebase/app";
import { getAuth } from "firebase/auth";
import { getFirestore, collection, getDocs, limit, query } from "firebase/firestore";
import { getDatabase, ref, get } from "firebase/database";

const env = import.meta.env;

const firebaseConfig = {
    apiKey: env.VITE_FIREBASE_API_KEY,
    authDomain: env.VITE_FIREBASE_AUTH_DOMAIN,
    projectId: env.VITE_FIREBASE_PROJECT_ID,
    storageBucket: env.VITE_FIREBASE_STORAGE_BUCKET,
    messagingSenderId: env.VITE_FIREBASE_MESSAGING_SENDER_ID,
    appId: env.VITE_FIREBASE_APP_ID,
    // Only needed if your project uses Realtime Database (not Firestore)
    databaseURL: env.VITE_FIREBASE_DATABASE_URL || undefined,
};

if (!firebaseConfig.apiKey || !firebaseConfig.projectId) {
    console.error("[Firebase] Missing settings. Create movekaki-web/.env.local and restart npm run dev.");
}

export const app = initializeApp(firebaseConfig);
export const auth = getAuth(app);
/** Cloud Firestore */
export const db = getFirestore(app);
/** Realtime Database (null if VITE_FIREBASE_DATABASE_URL is not set) */
export const rtdb = firebaseConfig.databaseURL ? getDatabase(app) : null;

/** Temporary check: reads from a collection (Firestore) or path (Realtime DB)
    and prints the result as text in the browser console (F12 > Console). */
export async function testFirebase(name: string) {
    console.log(`[Firebase] Connected to project "${firebaseConfig.projectId}"`);
    try {
        if (rtdb) {
            const snap = await get(ref(rtdb, name));
            console.log(`[Firebase] Realtime Database "${name}":\n` + JSON.stringify(snap.exists() ? snap.val() : null, null, 2));
        } else {
            const snap = await getDocs(query(collection(db, name), limit(3)));
            const docs = snap.docs.map(d => ({ id: d.id, ...d.data() }));
            console.log(`[Firebase] Firestore "${name}": ${snap.size} document(s) read\n` + JSON.stringify(docs, null, 2));
        }
    } catch (e) {
        console.error(`[Firebase] Read failed for "${name}":`, e);
    }
}