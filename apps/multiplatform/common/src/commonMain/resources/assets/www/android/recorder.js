// bubuLand: rekam panggilan di dalam WebView panggilan Android.
// Panggilan video: video lawan penuh + video sendiri kecil di pojok, suara kedua pihak dicampur.
// Panggilan suara: hanya suara kedua pihak.
// Membaca `activeCall` dari call.js (lingkup global skrip). Data dikirim ke Kotlin lewat
// antarmuka `BubuRecorder` (chunk base64, done, error) yang dipasang di CallView.android.kt.
var bubuRecorder = (function () {
  const VIDEO_TYPES = ["video/mp4;codecs=avc1,mp4a.40.2", "video/mp4", "video/webm;codecs=vp8,opus", "video/webm"]
  const AUDIO_TYPES = ["audio/mp4;codecs=mp4a.40.2", "audio/mp4", "audio/webm;codecs=opus", "audio/webm"]
  const FPS = 30
  const MAX_SIDE = 1280
  let rec = null

  function pickType(types) {
    for (const t of types) if (window.MediaRecorder && MediaRecorder.isTypeSupported(t)) return t
    return ""
  }

  function toBase64(buf) {
    const bytes = new Uint8Array(buf)
    let s = ""
    for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000))
    return btoa(s)
  }

  function mixAudio(call) {
    const ctx = new AudioContext()
    const dest = ctx.createMediaStreamDestination()
    const tracks = [...call.remoteStream.getAudioTracks(), ...call.localStream.getAudioTracks()]
    for (const t of tracks) ctx.createMediaStreamSource(new MediaStream([t])).connect(dest)
    ctx.resume().catch(() => {})
    return {ctx, tracks: dest.stream.getAudioTracks()}
  }

  function drawCover(g, v, x, y, w, h) {
    const vw = v.videoWidth, vh = v.videoHeight
    if (!vw || !vh) return
    const s = Math.max(w / vw, h / vh)
    const dw = vw * s, dh = vh * s
    g.save()
    g.beginPath()
    g.rect(x, y, w, h)
    g.clip()
    g.drawImage(v, x + (w - dw) / 2, y + (h - dh) / 2, dw, dh)
    g.restore()
  }

  function videoCanvas(call) {
    const remote = document.getElementById("remote-video-stream")
    const local = document.getElementById("local-video-stream")
    let w = remote.videoWidth || 720, h = remote.videoHeight || 1280
    const k = Math.min(1, MAX_SIDE / Math.max(w, h))
    w = Math.round((w * k) / 2) * 2
    h = Math.round((h * k) / 2) * 2
    const canvas = document.createElement("canvas")
    canvas.width = w
    canvas.height = h
    const g = canvas.getContext("2d")
    const timer = setInterval(() => {
      g.fillStyle = "#000"
      g.fillRect(0, 0, w, h)
      if (call.peerMediaSources.camera) drawCover(g, remote, 0, 0, w, h)
      if (call.localMediaSources.camera && local.videoWidth) {
        const pw = Math.round(w * 0.28), ph = Math.round((pw * local.videoHeight) / local.videoWidth)
        const m = Math.round(w * 0.03)
        drawCover(g, local, w - pw - m, h - ph - m, pw, ph)
      }
    }, 1000 / FPS)
    return {timer, track: canvas.captureStream(FPS).getVideoTracks()[0]}
  }

  function fail(message) {
    BubuRecorder.error(message)
  }

  function start(video) {
    if (rec) return
    if (typeof activeCall === "undefined" || !activeCall) return fail("no active call")
    const call = activeCall
    const mimeType = pickType(video ? VIDEO_TYPES : AUDIO_TYPES)
    if (!window.MediaRecorder) return fail("MediaRecorder not supported")
    try {
      const audio = mixAudio(call)
      const vid = video ? videoCanvas(call) : null
      const stream = new MediaStream([...(vid ? [vid.track] : []), ...audio.tracks])
      const opts = {audioBitsPerSecond: 128000}
      if (video) opts.videoBitsPerSecond = 2500000
      if (mimeType) opts.mimeType = mimeType
      const recorder = new MediaRecorder(stream, opts)
      let queue = Promise.resolve()
      recorder.ondataavailable = (e) => {
        if (!e.data || !e.data.size) return
        queue = queue.then(async () => BubuRecorder.chunk(toBase64(await e.data.arrayBuffer())))
      }
      recorder.onstop = () => {
        queue.then(() => BubuRecorder.done(recorder.mimeType || mimeType))
        cleanup()
      }
      recorder.onerror = (e) => {
        fail("recorder error: " + ((e.error && e.error.message) || e))
        cleanup()
      }
      // panggilan berakhir (endCall di call.js mengosongkan activeCall): hentikan dan simpan
      const watch = setInterval(() => {
        if (typeof activeCall === "undefined" || activeCall !== call) stop()
      }, 500)
      rec = {recorder, audio, vid, watch}
      recorder.start(1000)
    } catch (e) {
      cleanup()
      fail("start: " + e.message)
    }
  }

  function cleanup() {
    if (!rec) return
    clearInterval(rec.watch)
    if (rec.vid) {
      clearInterval(rec.vid.timer)
      rec.vid.track.stop()
    }
    rec.audio.ctx.close().catch(() => {})
    rec = null
  }

  function stop() {
    if (rec && rec.recorder.state !== "inactive") rec.recorder.stop()
  }

  return {start, stop, isRecording: () => !!rec}
})()
