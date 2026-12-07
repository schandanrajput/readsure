(function () {
    var MAX_SIDE = 1800;          // longest side after shrinking
    var MAX_BYTES = 1700 * 1024;  // server limit is 2 MB per file

    var form = document.getElementById('upload-form');
    var fileInput = document.getElementById('file-input');
    var photoInput = document.getElementById('photo-input');
    var scanBtn = document.getElementById('btn-scan');
    var overlay = document.getElementById('scan-overlay');
    var video = document.getElementById('scan-video');
    var msg = document.getElementById('scan-msg');
    if (!form) return;

    var stream = null;

    function toBlob(canvas, quality) {
        return new Promise(function (res) { canvas.toBlob(res, 'image/jpeg', quality); });
    }

    // Shrink a photo so a 5-8 MB phone picture fits the upload limit.
    async function shrink(source, w, h) {
        var scale = Math.min(1, MAX_SIDE / Math.max(w, h));
        var canvas = document.createElement('canvas');
        canvas.width = Math.round(w * scale);
        canvas.height = Math.round(h * scale);
        canvas.getContext('2d').drawImage(source, 0, 0, canvas.width, canvas.height);
        var q = 0.85, blob = await toBlob(canvas, q);
        while (blob.size > MAX_BYTES && q > 0.4) { q -= 0.1; blob = await toBlob(canvas, q); }
        return blob;
    }

    function submitBlob(blob, name) {
        var dt = new DataTransfer();
        dt.items.add(new File([blob], name, {type: 'image/jpeg'}));
        fileInput.files = dt.files;
        form.submit();
    }

    function stamp() { return new Date().toISOString().replace(/[-:T]/g, '').slice(0, 14); }

    // Option 2: the phone's own camera app (works over plain http too).
    photoInput.addEventListener('change', async function () {
        var f = photoInput.files[0];
        if (!f) return;
        try {
            var bmp = await createImageBitmap(f, {imageOrientation: 'from-image'});
            var blob = await shrink(bmp, bmp.width, bmp.height);
            submitBlob(blob, 'photo-' + stamp() + '.jpg');
        } catch (e) {
            if (f.size <= 2 * 1024 * 1024) { form.querySelector('input').files = photoInput.files; form.submit(); }
            else alert('Could not prepare this photo. Please try a smaller one.');
        }
    });

    // Option 1: live scanner with a guide frame.
    function stop() {
        if (stream) { stream.getTracks().forEach(function (t) { t.stop(); }); stream = null; }
        overlay.hidden = true;
    }

    scanBtn.addEventListener('click', async function () {
        if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia || !window.isSecureContext) {
            alert('Live scanning needs a secure (https) connection. Use "Take a photo" instead.');
            return;
        }
        try {
            stream = await navigator.mediaDevices.getUserMedia({
                video: {facingMode: {ideal: 'environment'}, width: {ideal: 2560}, height: {ideal: 1440}}, audio: false});
            video.srcObject = stream;
            overlay.hidden = false;
        } catch (e) {
            alert('Camera permission was denied or no camera was found.');
        }
    });

    document.getElementById('scan-cancel').addEventListener('click', stop);

    document.getElementById('scan-snap').addEventListener('click', async function () {
        if (!video.videoWidth) return;
        // Crop to the guide frame (centre 90% width, 80% height) so background is dropped.
        var vw = video.videoWidth, vh = video.videoHeight;
        var cw = Math.round(vw * 0.9), ch = Math.round(vh * 0.8);
        var cx = Math.round((vw - cw) / 2), cy = Math.round((vh - ch) / 2);
        var crop = document.createElement('canvas');
        crop.width = cw; crop.height = ch;
        crop.getContext('2d').drawImage(video, cx, cy, cw, ch, 0, 0, cw, ch);
        var blob = await shrink(crop, cw, ch);
        stop();
        submitBlob(blob, 'scan-' + stamp() + '.jpg');
    });
})();
