const MAX_PDF_SIZE_BYTES = 20 * 1024 * 1024; // 20 MB

const elements = {
    sidebar: document.getElementById("sidebar"),
    sidebarBackdrop: document.getElementById("sidebarBackdrop"),
    openSidebarBtn: document.getElementById("openSidebarBtn"),
    closeSidebarBtn: document.getElementById("closeSidebarBtn"),
    newSessionBtn: document.getElementById("newSessionBtn"),
    dropZone: document.getElementById("dropZone"),
    pdfInput: document.getElementById("pdfInput"),
    docFileName: document.getElementById("docFileName"),
    docMeta: document.getElementById("docMeta"),
    docStatusBadge: document.getElementById("docStatusBadge"),
    docStatusText: document.getElementById("docStatusText"),
    suggestionsSection: document.getElementById("suggestionsSection"),
    apiKeyDot: document.getElementById("apiKeyDot"),
    apiKeyStatus: document.getElementById("apiKeyStatus"),
    topbarDot: document.getElementById("topbarDot"),
    topbarDocTitle: document.getElementById("topbarDocTitle"),
    clearChatBtn: document.getElementById("clearChatBtn"),
    errorBanner: document.getElementById("errorBanner"),
    errorBannerText: document.getElementById("errorBannerText"),
    dismissErrorBtn: document.getElementById("dismissErrorBtn"),
    chatMessages: document.getElementById("chatMessages"),
    emptyState: document.getElementById("emptyState"),
    welcomeUploadBtn: document.getElementById("welcomeUploadBtn"),
    chatForm: document.getElementById("chatForm"),
    questionInput: document.getElementById("questionInput"),
    sendBtn: document.getElementById("sendBtn")
};

let appState = {
    status: "idle",
    fileName: null,
    fileSize: 0,
    chunkCount: 0,
    apiKeyConfigured: false,
    isUploading: false,
    isAsking: false
};

// Initialize page on load
document.addEventListener("DOMContentLoaded", () => {
    bindEvents();
    fetchStatus();
});

function bindEvents() {
    // Mobile sidebar controls
    elements.openSidebarBtn.addEventListener("click", () => toggleSidebar(true));
    elements.closeSidebarBtn.addEventListener("click", () => toggleSidebar(false));
    elements.sidebarBackdrop.addEventListener("click", () => toggleSidebar(false));

    // Welcome upload button opens file picker (and opens sidebar on mobile)
    elements.welcomeUploadBtn.addEventListener("click", () => {
        elements.pdfInput.click();
    });

    // Drop zone click & keyboard support
    elements.dropZone.addEventListener("click", () => {
        if (!appState.isUploading) {
            elements.pdfInput.click();
        }
    });
    elements.dropZone.addEventListener("keydown", (event) => {
        if ((event.key === "Enter" || event.key === " ") && !appState.isUploading) {
            event.preventDefault();
            elements.pdfInput.click();
        }
    });

    // Drag and drop events
    ["dragenter", "dragover"].forEach((evt) => {
        elements.dropZone.addEventListener(evt, (event) => {
            event.preventDefault();
            if (!appState.isUploading) {
                elements.dropZone.classList.add("drag-over");
            }
        });
    });

    ["dragleave", "drop"].forEach((evt) => {
        elements.dropZone.addEventListener(evt, (event) => {
            event.preventDefault();
            elements.dropZone.classList.remove("drag-over");
        });
    });

    elements.dropZone.addEventListener("drop", (event) => {
        if (appState.isUploading) return;
        const files = event.dataTransfer?.files;
        if (files && files.length > 0) {
            handlePdfSelection(files[0]);
        }
    });

    elements.pdfInput.addEventListener("change", () => {
        if (elements.pdfInput.files && elements.pdfInput.files.length > 0) {
            handlePdfSelection(elements.pdfInput.files[0]);
        }
        elements.pdfInput.value = "";
    });

    // Reset document & chat
    elements.newSessionBtn.addEventListener("click", handleResetSession);
    elements.clearChatBtn.addEventListener("click", clearMessagesOnly);
    elements.dismissErrorBtn.addEventListener("click", hideError);

    // Suggested quick questions
    document.querySelectorAll(".suggestion-chip").forEach((chip) => {
        chip.addEventListener("click", () => {
            const q = chip.getAttribute("data-question");
            if (q && appState.status === "ready" && !appState.isAsking && !appState.isUploading) {
                toggleSidebar(false);
                submitQuestion(q);
            }
        });
    });

    // Chat form submit & Enter key
    elements.chatForm.addEventListener("submit", (event) => {
        event.preventDefault();
        const question = elements.questionInput.value.trim();
        if (question) {
            submitQuestion(question);
        }
    });

    elements.questionInput.addEventListener("input", autoResizeTextarea);
    elements.questionInput.addEventListener("keydown", (event) => {
        if (event.key === "Enter" && !event.shiftKey) {
            event.preventDefault();
            const question = elements.questionInput.value.trim();
            if (question && !elements.sendBtn.disabled) {
                submitQuestion(question);
            }
        }
    });
}

function toggleSidebar(open) {
    elements.sidebar.classList.toggle("open", open);
    elements.sidebarBackdrop.classList.toggle("visible", open);
}

async function fetchStatus() {
    try {
        const res = await fetch("/api/status");
        const data = await res.json();
        applyServerStatus(data);
    } catch (err) {
        showError("Unable to reach the Java backend server. Make sure WebServer is running.");
    }
}

function applyServerStatus(data) {
    appState.status = data.status || "idle";
    appState.fileName = data.fileName || null;
    appState.fileSize = data.fileSize || 0;
    appState.chunkCount = data.chunkCount || 0;
    appState.apiKeyConfigured = Boolean(data.apiKeyConfigured);

    // Update API key indicator (without exposing any key)
    if (appState.apiKeyConfigured) {
        elements.apiKeyDot.className = "status-dot dot-ok";
        elements.apiKeyStatus.textContent = "Backend & Gemini API ready";
    } else {
        elements.apiKeyDot.className = "status-dot dot-warn";
        elements.apiKeyStatus.textContent = "GEMINI_API_KEY missing";
    }

    updateDocumentUI();
}

function updateDocumentUI() {
    const { status, fileName, fileSize, chunkCount, isUploading, isAsking } = appState;

    // Document card details
    if (fileName) {
        elements.docFileName.textContent = fileName;
        const sizeText = formatBytes(fileSize);
        if (status === "ready") {
            elements.docMeta.textContent = `${sizeText} \u2022 ${chunkCount} chunks indexed`;
        } else if (status === "processing" || isUploading) {
            elements.docMeta.textContent = `${sizeText} \u2022 Extracting & embedding...`;
        } else {
            elements.docMeta.textContent = sizeText;
        }
    } else {
        elements.docFileName.textContent = "No PDF uploaded";
        elements.docMeta.textContent = "Upload a document to begin";
    }

    // Status badge & topbar pill
    elements.docStatusBadge.className = "status-badge";
    if (status === "processing" || isUploading) {
        elements.docStatusBadge.classList.add("status-processing");
        elements.docStatusText.textContent = "Processing PDF...";
        elements.topbarDot.className = "status-dot";
        elements.topbarDot.style.background = "var(--warning)";
        elements.topbarDocTitle.textContent = `Processing ${fileName || "PDF"}...`;
    } else if (status === "ready") {
        elements.docStatusBadge.classList.add("status-ready");
        elements.docStatusText.textContent = "Ready to chat";
        elements.topbarDot.className = "status-dot dot-ok";
        elements.topbarDot.style.background = "";
        elements.topbarDocTitle.textContent = `${fileName} (${chunkCount} chunks)`;
    } else if (status === "error") {
        elements.docStatusBadge.classList.add("status-error");
        elements.docStatusText.textContent = "Processing failed";
        elements.topbarDot.className = "status-dot dot-warn";
        elements.topbarDot.style.background = "";
        elements.topbarDocTitle.textContent = "Upload failed";
    } else {
        elements.docStatusBadge.classList.add("status-idle");
        elements.docStatusText.textContent = "Waiting for PDF";
        elements.topbarDot.className = "status-dot";
        elements.topbarDot.style.background = "";
        elements.topbarDocTitle.textContent = "No active document";
    }

    // Drop zone & input controls
    elements.dropZone.classList.toggle("is-disabled", isUploading || isAsking);
    elements.suggestionsSection.classList.toggle("hidden", status !== "ready");

    const canChat = status === "ready" && !isUploading && !isAsking;
    elements.questionInput.disabled = status !== "ready" || isUploading;
    elements.sendBtn.disabled = !canChat;
    elements.questionInput.placeholder = status === "ready"
        ? `Ask a question about ${fileName}...`
        : "Upload a PDF document first to ask a question...";
}

async function handlePdfSelection(file) {
    hideError();

    // Client-side validation for clear instant feedback
    if (!file.name.toLowerCase().endsWith(".pdf")) {
        showError("Invalid file type. Please select a valid .pdf file.");
        return;
    }

    if (file.size === 0) {
        showError("The selected PDF file is empty.");
        return;
    }

    if (file.size > MAX_PDF_SIZE_BYTES) {
        showError(`"${file.name}" is too large (${formatBytes(file.size)}). Maximum allowed size is 20 MB.`);
        return;
    }

    appState.isUploading = true;
    appState.status = "processing";
    appState.fileName = file.name;
    appState.fileSize = file.size;
    appState.chunkCount = 0;
    updateDocumentUI();

    const formData = new FormData();
    formData.append("file", file);

    try {
        const res = await fetch("/api/upload", {
            method: "POST",
            body: formData
        });
        const data = await res.json();

        if (!res.ok) {
            throw new Error(data.error || "Failed to process the uploaded PDF.");
        }

        // Clear previous chat conversation when a new document is loaded
        clearMessagesOnly();
        applyServerStatus(data);
        addSystemMessage(`Loaded "${data.fileName}" (${data.chunkCount} chunks). Ask your first question below!`);
        toggleSidebar(false);
        elements.questionInput.focus();
    } catch (err) {
        appState.status = "error";
        appState.chunkCount = 0;
        showError(err.message || "An error occurred while uploading the PDF.");
    } finally {
        appState.isUploading = false;
        updateDocumentUI();
    }
}

async function submitQuestion(question) {
    if (appState.status !== "ready" || appState.isAsking || appState.isUploading) {
        return;
    }

    hideError();
    elements.emptyState.classList.add("hidden");

    addMessage("user", question);
    elements.questionInput.value = "";
    autoResizeTextarea();

    appState.isAsking = true;
    updateDocumentUI();
    const loaderRow = addLoadingMessage();

    try {
        const res = await fetch("/api/ask", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ question })
        });
        const data = await res.json();

        loaderRow.remove();

        if (!res.ok) {
            throw new Error(data.error || "Unable to generate an answer.");
        }

        addMessage("assistant", data.answer);
    } catch (err) {
        loaderRow.remove();
        showError(err.message || "Failed to contact the server.");
    } finally {
        appState.isAsking = false;
        updateDocumentUI();
        elements.questionInput.focus();
    }
}

async function handleResetSession() {
    if (appState.isUploading || appState.isAsking) return;

    hideError();
    try {
        const res = await fetch("/api/clear", { method: "POST" });
        const data = await res.json();
        if (!res.ok) {
            throw new Error(data.error || "Could not reset session.");
        }
        clearMessagesOnly();
        applyServerStatus(data);
        toggleSidebar(false);
    } catch (err) {
        showError(err.message || "Failed to clear current document.");
    }
}

function clearMessagesOnly() {
    const rows = elements.chatMessages.querySelectorAll(".message-row");
    rows.forEach((row) => row.remove());
    elements.emptyState.classList.remove("hidden");
}

function addSystemMessage(text) {
    elements.emptyState.classList.add("hidden");
    const row = document.createElement("div");
    row.className = "message-row system";

    const bubble = document.createElement("div");
    bubble.className = "message-bubble";
    bubble.textContent = text;

    row.appendChild(bubble);
    elements.chatMessages.appendChild(row);
    scrollToBottom();
}

function addMessage(role, text) {
    elements.emptyState.classList.add("hidden");

    const row = document.createElement("div");
    row.className = `message-row ${role}`;

    if (role === "assistant") {
        const avatar = document.createElement("div");
        avatar.className = "avatar avatar-ai";
        avatar.textContent = "AI";
        row.appendChild(avatar);
    }

    const bubble = document.createElement("div");
    bubble.className = "message-bubble";

    const content = document.createElement("div");
    content.className = "message-text";
    if (role === "assistant") {
        content.innerHTML = formatAnswerHtml(text);
    } else {
        content.textContent = text;
    }
    bubble.appendChild(content);

    const footer = document.createElement("div");
    footer.className = "message-footer";

    const time = document.createElement("span");
    time.textContent = new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
    footer.appendChild(time);

    if (role === "assistant") {
        const copyBtn = document.createElement("button");
        copyBtn.type = "button";
        copyBtn.className = "copy-btn";
        copyBtn.textContent = "Copy";
        copyBtn.addEventListener("click", async () => {
            try {
                await navigator.clipboard.writeText(text);
                copyBtn.textContent = "Copied!";
                setTimeout(() => {
                    copyBtn.textContent = "Copy";
                }, 1500);
            } catch {
                copyBtn.textContent = "Copy failed";
            }
        });
        footer.appendChild(copyBtn);
    }

    bubble.appendChild(footer);
    row.appendChild(bubble);
    elements.chatMessages.appendChild(row);
    scrollToBottom();
}

function addLoadingMessage() {
    const row = document.createElement("div");
    row.className = "message-row assistant";

    const avatar = document.createElement("div");
    avatar.className = "avatar avatar-ai";
    avatar.textContent = "AI";
    row.appendChild(avatar);

    const bubble = document.createElement("div");
    bubble.className = "message-bubble";
    bubble.innerHTML = `
        <div class="typing-indicator">
            <div class="typing-dots"><span></span><span></span><span></span></div>
            <span>Searching PDF &amp; generating answer...</span>
        </div>
    `;

    row.appendChild(bubble);
    elements.chatMessages.appendChild(row);
    scrollToBottom();
    return row;
}

// Safely escape HTML first, then render simple bold, inline code, and bullet lists
function formatAnswerHtml(rawText) {
    const escaped = rawText
        .replace(/&/g, "&amp;")
        .replace(/</g, "&lt;")
        .replace(/>/g, "&gt;")
        .replace(/"/g, "&quot;");

    const lines = escaped.split(/\r?\n/);
    let html = "";
    let inList = false;

    for (const line of lines) {
        const trimmed = line.trim();
        const isBullet = /^[-*•]\s+/.test(trimmed);

        if (isBullet) {
            if (!inList) {
                html += "<ul>";
                inList = true;
            }
            const itemText = applyInlineFormatting(trimmed.replace(/^[-*•]\s+/, ""));
            html += `<li>${itemText}</li>`;
        } else {
            if (inList) {
                html += "</ul>";
                inList = false;
            }
            if (trimmed.length > 0) {
                html += `<p>${applyInlineFormatting(trimmed)}</p>`;
            }
        }
    }

    if (inList) {
        html += "</ul>";
    }

    return html || `<p>${applyInlineFormatting(escaped)}</p>`;
}

function applyInlineFormatting(text) {
    return text
        .replace(/`([^`]+)`/g, "<code>$1</code>")
        .replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>");
}

function autoResizeTextarea() {
    const el = elements.questionInput;
    el.style.height = "auto";
    el.style.height = Math.min(el.scrollHeight, 150) + "px";
}

function scrollToBottom() {
    elements.chatMessages.scrollTop = elements.chatMessages.scrollHeight;
}

function showError(message) {
    elements.errorBannerText.textContent = message;
    elements.errorBanner.classList.remove("hidden");
}

function hideError() {
    elements.errorBanner.classList.add("hidden");
    elements.errorBannerText.textContent = "";
}

function formatBytes(bytes) {
    if (!bytes || bytes <= 0) return "0 B";
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}
