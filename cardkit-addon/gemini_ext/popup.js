var D = {autoSend: true, pickMode: true, ringSend: true, ringBox: false};
chrome.storage.local.get(D, function (o) {
  Object.keys(D).forEach(function (k) {
    var e = document.getElementById(k); e.checked = o[k];
    e.addEventListener('change', function () { var x = {}; x[k] = e.checked; chrome.storage.local.set(x); });
  });
});

document.getElementById('copyLog').addEventListener('click', function () {
  chrome.storage.local.get({debugLog: ''}, function (o) {
    navigator.clipboard.writeText(o.debugLog || '(ยังไม่มี log)').then(function () {
      document.getElementById('done').textContent = 'คัดลอกแล้ว';
    });
  });
});
