var s = document.getElementById('s');
chrome.storage.local.get({autoSend: true}, function (o) { s.checked = o.autoSend; });
s.addEventListener('change', function () { chrome.storage.local.set({autoSend: s.checked}); });
