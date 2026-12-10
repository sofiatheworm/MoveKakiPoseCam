# MoveKaki – Physiotherapist Web Dashboard

React + TypeScript + Vite + Tailwind CSS, set up as a Visual Studio solution.
The site currently runs on sample data. No database is connected yet.

## 1. Install once

1. **Node.js LTS** (20 or newer): https://nodejs.org. Restart your PC afterwards.
2. **Visual Studio Community 2022** with the **Node.js development** workload
   (Visual Studio Installer > Modify > Workloads > *Node.js development*).
   The *ASP.NET and web development* workload also includes the JavaScript project support.

## 2. Open and run in Visual Studio

1. Unzip the folder somewhere outside OneDrive if possible (e.g. `C:\Projects\MoveKaki`).
2. Double-click **`MoveKaki.sln`**.
3. On first open, Visual Studio runs `npm install` automatically (watch the *Output* window, “npm” pane).
   If it doesn't, right-click the **npm** node in Solution Explorer > **Install npm packages**.
4. Press **F5** (or the green Start button). Visual Studio runs `npm run dev` and opens
   **http://localhost:5173** in Edge.
5. Sign in with anything. The login is not connected yet.

Edits to files in `src/` show up in the browser immediately.

### If the project won't load in Visual Studio
Some Visual Studio versions want a different JavaScript SDK version. Either:
- **File > Open > Folder…**, choose the `movekaki-web` folder, then in **View > Terminal** run
  `npm install` then `npm run dev`; **or**
- create a new **“Standalone TypeScript React Project”** in Visual Studio, then copy this project's
  `src/` folder, `index.html`, `package.json` and `vite.config.ts` over the new project's files.

### Without Visual Studio (any terminal)
```
cd movekaki-web
npm install
npm run dev        # http://localhost:5173
```

## 3. Local hosting (production build)

```
npm run build      # type-checks and builds into dist/
npm run preview    # serves dist/ at http://localhost:4173
```
`dist/` is a plain static site, so you can also host it with IIS, `npx serve dist`, or Firebase Hosting.

## Project layout

```
MoveKaki/
├─ MoveKaki.sln              ← open this in Visual Studio
└─ movekaki-web/
   ├─ movekaki-web.esproj    ← Visual Studio JavaScript project (runs npm run dev on F5)
   ├─ .vscode/launch.json    ← which browser/URL Visual Studio opens
   ├─ package.json           ← npm scripts and dependencies
   ├─ vite.config.ts         ← dev server port 5173
   ├─ index.html
   └─ src/
      ├─ main.tsx            ← entry point
      ├─ App.tsx             ← all pages and components
      └─ index.css           ← Tailwind + custom styles
```

## Where to connect the database (in `src/App.tsx`)

| What | Where it is now | What to replace it with |
|---|---|---|
| Patients, adherence, accuracy, trends, EQ-5D, game stats | `const patients: Patient[] = [...]` near the top | Data loaded from the database (patients + their sessions + EQ-5D records) |
| AI suggestions | `const initialSuggestions` and `useState(initialSuggestions)` in `App()` | Suggestions read from or written to the database. *Approve & assign* should create the new exercise for the patient |
| Assign exercise form | `Prescriptions` component, *Save & send to app* button | Write the assignment to the database so the Android app picks it up |
| Messages | `Messages` component (fixed text) | Read and write messages per patient |
| Session results page | `ExerciseAnalysis` component | The selected session's reps, accuracy, joint angles and corrections |
| Login | `Login` component, `onLogin` | Real sign-in (e.g. Firebase Authentication) |
| CSV / graph export | `downloadCSV` in `Research`, `exportPng` / `exportSvg` | Already works. It just needs real data in `patients` |

The `Patient` type near the top of `App.tsx` lists every field the pages use. It's a good guide
for what the database needs to provide.

To add Firebase: `npm install firebase`, then put your web-app config in a `.env.local` file
(already ignored by git) and read it with `import.meta.env.VITE_...`.
