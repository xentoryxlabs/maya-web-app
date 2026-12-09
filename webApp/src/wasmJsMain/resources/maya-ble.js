// Maya setup over Bluetooth from the browser (Web Bluetooth + Web Crypto). Same "S2" nearby pairing as the phone app:
// ECDH P-256 with commit-reveal, a 6-digit code both sides show, T1 pressed on Maya, AES-GCM for the claim code and Wi-Fi.
// Every function returns a JSON string and never throws: {"ok":true,...} or {"err":"words for the person"}.
(function () {
  const SVC = '4d415941-0001-1000-8000-00805f9b34fb';
  const uuid = (c) => `4d415941-${c}-1000-8000-00805f9b34fb`;
  const enc = new TextEncoder(), dec = new TextDecoder();
  const hex = (b) => [...new Uint8Array(b)].map((x) => x.toString(16).padStart(2, '0')).join('');
  const unhex = (h) => Uint8Array.from(h.match(/../g) || [], (x) => parseInt(x, 16));
  const wait = (ms) => new Promise((r) => setTimeout(r, ms));
  const S = { ch: {}, key: null, transcript: '', confirmed: false, lastFailure: null, dev: null };

  const sha256 = async (b) => new Uint8Array(await crypto.subtle.digest('SHA-256', b));
  async function hmac(keyBytes, data) {
    const k = await crypto.subtle.importKey('raw', keyBytes, { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
    return new Uint8Array(await crypto.subtle.sign('HMAC', k, data));
  }
  const cat = (a, b) => { const o = new Uint8Array(a.length + b.length); o.set(a); o.set(b, a.length); return o; };
  const same = (a, b) => a.length === b.length && a.every((v, i) => v === b[i]);
  const aesKey = (usage) => crypto.subtle.importKey('raw', S.key, 'AES-GCM', false, [usage]);

  async function read(code) {
    const v = await S.ch[code].readValue();
    return dec.decode(new Uint8Array(v.buffer, v.byteOffset, v.byteLength));
  }
  async function readBytes(code) {
    const v = await S.ch[code].readValue();
    return new Uint8Array(v.buffer, v.byteOffset, v.byteLength);
  }
  async function write(code, text) {
    const data = enc.encode(text);
    const c = S.ch[code];
    if (c.writeValueWithResponse) await c.writeValueWithResponse(data); else await c.writeValue(data);
  }
  const fail = (e) => JSON.stringify({ err: friendly(e) });
  function friendly(e) {
    const m = (e && e.message) || String(e);
    if (e && e.name === 'NotFoundError') return 'No Maya was chosen. Switch Maya on, open her Setup screen, and try again.';
    if (e && e.name === 'SecurityError') return 'The browser blocked Bluetooth here. Use https and allow Bluetooth.';
    if (/disconnected|GATT/i.test(m)) return 'The Bluetooth link to Maya dropped. Keep Maya close and try again.';
    return m;
  }

  function close() {
    try { if (S.dev && S.dev.gatt && S.dev.gatt.connected) S.dev.gatt.disconnect(); } catch (e) {}
    S.ch = {}; S.key = null; S.transcript = ''; S.confirmed = false; S.lastFailure = null; S.dev = null; S.approval = null;
  }

  window.mayaBleSupported = function () { return !!(navigator.bluetooth && window.isSecureContext); };
  window.mayaBleClose = function () { close(); return true; };

  // Pick a Maya, link up, swap keys. Resolves with the 6-digit code to compare with the one on Maya's screen.
  window.mayaBleStart = async function () {
    try {
      close();
      if (!window.mayaBleSupported()) return JSON.stringify({ err: 'This browser cannot use Bluetooth. Use Chrome or Edge, on https.' });
      const dev = await navigator.bluetooth.requestDevice({ filters: [{ services: [SVC] }] });
      S.dev = dev;
      const server = await dev.gatt.connect();
      const svc = await server.getPrimaryService(SVC);
      for (const c of ['0007', '0009', '000a', '000b', '000c']) {
        try { S.ch[c] = await svc.getCharacteristic(uuid(c)); } catch (e) { if (c !== '000c') throw new Error('Secure setup is unavailable on this Maya. Update her firmware first.'); }
      }
      const hello = JSON.parse(await read('0009'));
      if (hello.version !== 1) throw new Error('Unknown Maya setup version.');
      if (!(String(hello.modes || '').split(',').map((s) => s.trim()).includes('S2') && hello.s2Commit)) throw new Error('This Maya needs a firmware update for nearby setup.');
      const pair = await crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits']);
      const phonePub = hex(await crypto.subtle.exportKey('raw', pair.publicKey));
      await write('000a', JSON.stringify({ mode: 'S2', publicKey: phonePub }));
      const reply = JSON.parse(await read('000a'));
      const r = reply.reveal;
      if (!/^[0-9a-f]{32}$/.test(r)) throw new Error('Invalid answer from Maya.');
      const expected = await sha256(enc.encode('maya-s2-commit|' + r));
      if (!same(expected, unhex(hello.s2Commit))) throw new Error("Maya's pairing answer didn't match. Try again.");
      const devKey = await crypto.subtle.importKey('raw', unhex(hello.publicKey), { name: 'ECDH', namedCurve: 'P-256' }, false, []);
      const secret = new Uint8Array(await crypto.subtle.deriveBits({ name: 'ECDH', public: devKey }, pair.privateKey, 256));
      S.transcript = `maya-provision-v2|${hello.deviceId}|${hello.publicKey}|${phonePub}|${hello.nonce}|${r}`;
      const salt = await sha256(enc.encode('maya-s2|' + r));
      const prk = await hmac(salt, secret);
      S.key = await hmac(prk, cat(enc.encode(S.transcript), Uint8Array.of(1)));
      const mac = await hmac(S.key, enc.encode('sas|' + S.transcript));
      const n = ((mac[0] << 24) | (mac[1] << 16) | (mac[2] << 8) | mac[3]) >>> 0;
      const sas = String(n % 1000000).padStart(6, '0');
      S.approval = reply.robotProof ? { devicePub: hello.publicKey, phonePub, nonce: hello.nonce, reveal: r, robotProof: reply.robotProof } : null;
      return JSON.stringify({ ok: true, deviceId: hello.deviceId, edition: hello.edition || null, sas, approval: S.approval });
    } catch (e) { close(); return fail(e); }
  };

  // Maya's owner already proved by the server (an owned Maya): hand it over in place of pressing T1.
  window.mayaBleOwnerProof = async function (proof) {
    try { await write('000a', JSON.stringify({ ownerProof: proof })); return JSON.stringify({ ok: true }); } catch (e) { return fail(e); }
  };

  // Waits up to a minute for T1 on Maya, then opens the claim code she sends.
  window.mayaBleAwaitConfirm = async function () {
    try {
      const end = Date.now() + 62000;
      while (Date.now() < end) {
        const st = JSON.parse(await read('000a'));
        if (st.state === 'confirmed') {
          const expected = await hmac(S.key, enc.encode('server|' + S.transcript));
          if (!same(expected, unhex(st.proof))) { close(); return JSON.stringify({ err: "Maya's confirmation didn't verify. Try again." }); }
          const key = await aesKey('decrypt');
          const plain = await crypto.subtle.decrypt({ name: 'AES-GCM', iv: unhex(st.claim.nonce), additionalData: enc.encode('claim|' + S.transcript), tagLength: 128 }, key, unhex(st.claim.data));
          const code = dec.decode(plain);
          if (!/^[0-9a-f]{32}$/.test(code)) throw new Error('Invalid claim code from Maya.');
          S.confirmed = true;
          return JSON.stringify({ ok: true, claimCode: code });
        }
        if (st.state === 'rejected') { close(); return JSON.stringify({ err: "Pairing was cancelled on Maya, or the code wasn't confirmed in time. Try again." }); }
        await wait(500);
      }
      close();
      return JSON.stringify({ err: "Maya's T1 button wasn't pressed in time. Try again." });
    } catch (e) { close(); return fail(e); }
  };

  // Wi-Fi networks Maya herself can see, if her firmware lists them.
  window.mayaBleNetworks = async function () {
    try {
      if (!S.ch['000c']) return JSON.stringify({ ok: true, networks: [] });
      const j = JSON.parse(await read('000c'));
      return JSON.stringify({ ok: true, networks: (j.networks || []).filter((n) => n.ssid).map((n) => ({ ssid: n.ssid, rssi: n.rssi || -90, secure: n.secure !== false })) });
    } catch (e) { return JSON.stringify({ ok: true, networks: [] }); }
  };

  // Seals the Wi-Fi (and Maya's name) and waits for her to join. status: ok | wrong | failed
  window.mayaBleSendWifi = async function (ssid, password, name) {
    try {
      if (!S.confirmed) throw new Error('Confirm the code on Maya first.');
      const n = enc.encode(ssid), p = enc.encode(password), nick = enc.encode(name);
      if (n.length < 1 || n.length > 32 || p.length > 64 || nick.length > 48) throw new Error('Wi-Fi name, password or Maya name is too long.');
      if ([...n, ...p, ...nick].includes(0)) throw new Error('Those characters are not allowed.');
      const plain = new Uint8Array(3 + n.length + p.length + nick.length);
      plain.set([n.length, p.length, nick.length]); plain.set(n, 3); plain.set(p, 3 + n.length); plain.set(nick, 3 + n.length + p.length);
      const iv = crypto.getRandomValues(new Uint8Array(12));
      const key = await aesKey('encrypt');
      const ct = new Uint8Array(await crypto.subtle.encrypt({ name: 'AES-GCM', iv, additionalData: enc.encode('credentials|' + S.transcript), tagLength: 128 }, key, plain));
      const retry = S.lastFailure !== null; const sentAt = Date.now(); let joining = false;
      await write('000b', JSON.stringify({ nonce: hex(iv), data: hex(ct) }));
      const end = Date.now() + 65000;
      while (Date.now() < end) {
        await wait(1000);
        const st = (await readBytes('0007'))[0];
        if (retry && !joining && st === S.lastFailure && Date.now() - sentAt < 4000) continue;
        if (st === 1) joining = true;
        else if (st === 2 || st === 4) { close(); return JSON.stringify({ ok: true, status: 'ok' }); }
        else if (st === 5) { S.lastFailure = 5; return JSON.stringify({ ok: true, status: 'wrong' }); }
        else if (st === 3) { S.lastFailure = 3; return JSON.stringify({ ok: true, status: 'failed' }); }
      }
      close();
      return JSON.stringify({ err: 'Maya did not answer in time. Check her Wi-Fi and try again.' });
    } catch (e) { return fail(e); }
  };
})();
