var D = {autoSend: true, ringSend: true, ringBox: false, pickModel: true};
chrome.storage.local.get(D, function (o) {
  Object.keys(D).forEach(function (k) {
    var e = document.getElementById(k); e.checked = o[k];
    e.addEventListener('change', function () { var x = {}; x[k] = e.checked; chrome.storage.local.set(x); });
  });
});
