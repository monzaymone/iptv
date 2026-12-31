import { initializeApp } from 'firebase/app';
import { getAuth, GoogleAuthProvider, onAuthStateChanged, signInWithPopup, signOut } from 'firebase/auth';
import { collection, deleteDoc, doc, getFirestore, onSnapshot, setDoc } from 'firebase/firestore';
import firebaseConfig from '../firebase-applet-config.json';

// Normalize 127.0.0.1 to localhost so Firebase Auth authorized domain matches.
const standaloneUrl = new URL(window.location.href);
if (standaloneUrl.hostname === '127.0.0.1') {
  standaloneUrl.hostname = 'localhost';
  window.location.replace(standaloneUrl.toString());
}

const app = initializeApp(firebaseConfig);
const db = getFirestore(app, firebaseConfig.firestoreDatabaseId);
const auth = getAuth(app);

const OperationType = {
  CREATE: 'create',
  UPDATE: 'update',
  DELETE: 'delete',
  LIST: 'list',
  GET: 'get',
  WRITE: 'write',
};

function handleFirestoreError(error, operationType, path) {
  const u = auth.currentUser;
  const errInfo = {
    error: error instanceof Error ? error.message : String(error),
    operationType,
    path,
    authInfo: {
      userId: u?.uid ?? null,
      email: u?.email ?? null,
      emailVerified: u?.emailVerified ?? null,
      isAnonymous: u?.isAnonymous ?? null,
      tenantId: u?.tenantId ?? null,
      providerInfo: u?.providerData?.map((p) => ({ providerId: p.providerId, email: p.email })) || [],
    },
  };
  console.error('Firestore Error: ', JSON.stringify(errInfo));
  throw new Error(JSON.stringify(errInfo));
}

const elSignIn = document.getElementById('btn-signin');
const elSignOut = document.getElementById('btn-signout');
const elEmbedded = document.getElementById('embedded-fallback');
const elOpenBrowser = document.getElementById('open-browser-link');
const elPairCode = document.getElementById('pair-code');
const elBtnLink = document.getElementById('btn-link');
const elPairStatus = document.getElementById('pair-status');
const elPlaylistsSubtitle = document.getElementById('playlists-subtitle');
const elPlaylistsSignedIn = document.getElementById('playlists-signed-in');
const elUserPill = document.getElementById('user-pill');
const elProfilesList = document.getElementById('profiles-list');
const elForm = document.getElementById('add-profile-form');
const elPfType = document.getElementById('pf-type');
const elPfUrlLabel = document.getElementById('pf-url-label');
const elPfUrl = document.getElementById('pf-url');
const elPfUserWrap = document.getElementById('pf-user-wrap');
const elProfileStatus = document.getElementById('profile-status');

elOpenBrowser.href = standaloneUrl.toString();
if (window.self !== window.top) {
  elEmbedded.classList.remove('hidden');
}

const initialCode = new URLSearchParams(window.location.search).get('code');
if (initialCode) {
  elPairCode.value = initialCode.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 6);
}

function showStatus(el, msg, ok) {
  el.textContent = msg;
  el.className = `status show ${ok ? 'ok' : 'err'}`;
}

function clearStatus(el) {
  el.textContent = '';
  el.className = 'status';
}

function updateTypeFields() {
  const isXtream = elPfType.value === 'XTREAM';
  elPfUrlLabel.textContent = isXtream ? 'Server URL' : 'Playlist URL';
  elPfUrl.placeholder = isXtream ? 'http://example.com:8080' : 'http://example.com/playlist.m3u';
  elPfUserWrap.classList.toggle('hidden', !isXtream);
}
elPfType.addEventListener('change', updateTypeFields);
updateTypeFields();

async function ensureSignedIn() {
  if (auth.currentUser) return auth.currentUser;
  try {
    const cred = await signInWithPopup(auth, new GoogleAuthProvider());
    return cred.user;
  } catch (err) {
    const code = err?.code || '';
    if (
      code === 'auth/popup-blocked' ||
      code === 'auth/popup-closed-by-user' ||
      code === 'auth/cancelled-popup-request' ||
      code === 'auth/unauthorized-domain'
    ) {
      elEmbedded.classList.remove('hidden');
    }
    throw err;
  }
}

elSignIn.addEventListener('click', async () => {
  try {
    await ensureSignedIn();
  } catch (err) {
    showStatus(elPairStatus, err?.message || 'Sign-in cancelled or blocked.', false);
  }
});

elSignOut.addEventListener('click', async () => {
  await signOut(auth);
  clearStatus(elPairStatus);
  clearStatus(elProfileStatus);
});

elBtnLink.addEventListener('click', async () => {
  const code = elPairCode.value.toUpperCase().replace(/[^A-Z0-9]/g, '');
  if (code.length !== 6) {
    showStatus(elPairStatus, 'Enter the 6-character code shown on your TV.', false);
    return;
  }
  elBtnLink.disabled = true;
  clearStatus(elPairStatus);
  try {
    const user = await ensureSignedIn();
    const idToken = await user.getIdToken(true);
    const refreshToken = user.refreshToken;
    const resp = await fetch('/api/pair/complete', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${idToken}`,
      },
      body: JSON.stringify({ code, refreshToken }),
    });
    const data = await resp.json();
    if (!resp.ok) {
      throw new Error(data.error || `Pairing failed (${resp.status})`);
    }
    showStatus(elPairStatus, `TV linked to ${data.email || user.email}! Look at your TV screen.`, true);
  } catch (err) {
    showStatus(elPairStatus, err?.message || 'Could not link TV.', false);
  } finally {
    elBtnLink.disabled = false;
  }
});

let unsubProfiles = null;

function renderProfiles(uid, docs) {
  elProfilesList.innerHTML = '';
  if (!docs.length) {
    const empty = document.createElement('p');
    empty.className = 'note';
    empty.textContent = 'No cloud playlists yet. Add one below and it will sync to your linked TVs.';
    elProfilesList.appendChild(empty);
    return;
  }
  for (const d of docs) {
    const row = document.createElement('div');
    row.className = 'profile-item';

    const meta = document.createElement('div');
    meta.className = 'profile-meta';
    const title = document.createElement('div');
    title.className = 'profile-title';
    title.textContent = `${d.name} (${d.type === 'XTREAM' ? 'Xtream' : 'M3U'})`;
    const url = document.createElement('div');
    url.className = 'profile-url';
    url.textContent = d.type === 'XTREAM' && d.username ? `${d.url} · ${d.username}` : d.url;
    meta.append(title, url);

    const del = document.createElement('button');
    del.type = 'button';
    del.className = 'btn-danger';
    del.textContent = 'Delete';
    del.addEventListener('click', async () => {
      const p = `users/${uid}/profiles/${d.id}`;
      try {
        await deleteDoc(doc(db, 'users', uid, 'profiles', d.id));
      } catch (err) {
        try {
          handleFirestoreError(err, OperationType.DELETE, p);
        } catch (wrapped) {
          showStatus(elProfileStatus, wrapped.message, false);
        }
      }
    });

    row.append(meta, del);
    elProfilesList.appendChild(row);
  }
}

elForm.addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const user = auth.currentUser;
  if (!user) {
    try {
      await ensureSignedIn();
    } catch (err) {
      showStatus(elProfileStatus, err?.message || 'Sign in first.', false);
      return;
    }
  }
  const activeUser = auth.currentUser;
  if (!activeUser) return;

  const name = document.getElementById('pf-name').value.trim();
  const type = elPfType.value;
  let url = elPfUrl.value.trim();
  if (type === 'XTREAM') {
    url = url.replace(/\/+$/, '');
  }
  if (!/^https?:\/\//i.test(url)) {
    showStatus(elProfileStatus, 'URL must start with http:// or https://', false);
    return;
  }
  const username = type === 'XTREAM' ? document.getElementById('pf-user').value.trim() : '';
  const epgUrl = document.getElementById('pf-epg').value.trim();
  const id = crypto.randomUUID();
  const now = Date.now();
  const path = `users/${activeUser.uid}/profiles/${id}`;

  try {
    await setDoc(doc(db, 'users', activeUser.uid, 'profiles', id), {
      ownerId: activeUser.uid,
      id,
      name: name.slice(0, 120),
      type,
      url: url.slice(0, 2048),
      username: username.slice(0, 200),
      epgUrl: epgUrl.slice(0, 2048),
      createdAt: now,
      updatedAt: now,
    });
    elForm.reset();
    updateTypeFields();
    showStatus(elProfileStatus, 'Saved to cloud. It will appear on your linked TVs on next sync.', true);
  } catch (err) {
    try {
      handleFirestoreError(err, OperationType.WRITE, path);
    } catch (wrapped) {
      showStatus(elProfileStatus, wrapped.message, false);
    }
  }
});

onAuthStateChanged(auth, (user) => {
  if (unsubProfiles) {
    unsubProfiles();
    unsubProfiles = null;
  }
  const signedIn = Boolean(user);
  elSignIn.classList.toggle('hidden', signedIn);
  elSignOut.classList.toggle('hidden', !signedIn);
  elPlaylistsSignedIn.classList.toggle('hidden', !signedIn);
  elPlaylistsSubtitle.classList.toggle('hidden', signedIn);

  if (!user) {
    elProfilesList.innerHTML = '';
    return;
  }
  elUserPill.textContent = `Signed in as ${user.email || user.displayName || user.uid}`;
  const path = `users/${user.uid}/profiles`;
  unsubProfiles = onSnapshot(
    collection(db, 'users', user.uid, 'profiles'),
    (snap) => {
      const list = snap.docs.map((d) => d.data()).sort((a, b) => (a.createdAt || 0) - (b.createdAt || 0));
      renderProfiles(user.uid, list);
    },
    (err) => {
      try {
        handleFirestoreError(err, OperationType.LIST, path);
      } catch (wrapped) {
        showStatus(elProfileStatus, wrapped.message, false);
      }
    }
  );
});
