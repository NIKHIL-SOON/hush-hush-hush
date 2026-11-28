# FlowLens Frontend

FlowLens is an operational business process reconstruction interface. It provides an intuitive interface for uploading Excel workbooks (`.xlsx`) containing business process event logs and visualizing the reconstructed process execution paths, timing metrics, and deviation findings.

## Prerequisites

- **Node.js**: v18.0.0 or later (v20+ recommended)
- **npm**: v9.0.0 or later
- **Backend API**: The FlowLens Java backend server running locally on `http://localhost:8080` (or configured via environment variable)

> **Important**: The backend server must be running for analysis requests to succeed. Without the running backend API, uploading files will return a connection or request error.

## Getting Started

### 1. Install Dependencies

Navigate to the `frontend` directory and install dependencies:

```bash
cd frontend
npm install
```

### 2. Configure Environment Variables (Optional)

By default, the frontend connects to `http://localhost:8080`. To override the backend URL, create a `.env` or `.env.local` file in the `frontend` root:

```env
VITE_API_BASE_URL=http://localhost:8080
```

### 3. Start Development Server

Run the Vite dev server:

```bash
npm run dev
```

The application will be accessible at `http://localhost:5173`.

### 4. Build for Production

To create an optimized production build:

```bash
npm run build
```

To preview the production build locally:

```bash
npm run preview
```

## Architecture & Features

- **App Shell**: Minimalist sidebar layout with navigation to **Discover** (process analysis) and **Dashboard** (operational overview).
- **Process Discovery**:
  - Drag-and-drop or click-to-browse `.xlsx` upload zone with client-side file type and 10 MB size limit validation.
  - Interactive file selection card with remove and analyze triggers.
  - Responsive loading skeleton indicators.
  - Inline error handling with error codes and human-readable server error messages.
  - **Summary Metrics**: High-level counts for total cases, completed cases, open cases, and identified findings.
  - **Findings Section**: Color-coded verdict badges (`CONFORMS`, `DEVIATION`, `INVESTIGATE`, `UNKNOWN`, `INCOMPLETE`, `INFO`), kind labels, case associations, and expandable sheet/row evidence references.
  - **Cases Table**: Interactive TanStack Table with Case ID search filtering, sortable columns, and expandable drawer panels displaying the reconstructed process path sequence and activity step details.
- **Styling**: Light-mode minimalist Lovable-style UI powered by Tailwind CSS 4 and shadcn/ui.
