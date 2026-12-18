/* rX-Labs WebUI bridge. Disuntik otomatis ke setiap halaman HTML modul. */
(function () {
  if (window.rx) return;
  var pend = {};
  var seq = 0;
  window.__rxDone = function (id, ok, out) {
    var p = pend[id];
    if (!p) return;
    delete pend[id];
    if (ok) p.res(out); else p.rej(new Error(out));
  };
  function get(k, d) {
    var v = __rx.get(String(k));
    return (v === null || v === undefined) ? d : v;
  }
  var rx = {
    get: get,
    set: function (k, v) { __rx.set(String(k), String(v)); },
    getBool: function (k, d) {
      var v = get(k, null);
      return v === null ? !!d : (v === '1' || v === 'true');
    },
    setBool: function (k, v) { __rx.set(String(k), v ? '1' : '0'); },
    getNum: function (k, d) {
      var v = parseFloat(get(k, ''));
      return isNaN(v) ? d : v;
    },
    getAll: function () { return JSON.parse(__rx.getAll()); },
    info: function () { return JSON.parse(__rx.info()); },
    pkg: function () { return rx.info().pkg; },
    run: function (script, args) {
      return new Promise(function (res, rej) {
        var id = ++seq;
        pend[id] = { res: res, rej: rej };
        __rx.run(id, String(script), JSON.stringify(args || {}));
      });
    },
    toast: function (s) { __rx.toast(String(s)); },
    close: function () { __rx.close(); }
  };
  window.rx = rx;

  /* Pengikat tanpa JS: data-rx-key, data-rx-show, data-rx-run */
  function init() {
    var vals = rx.getAll();
    var shows = document.querySelectorAll('[data-rx-show]');
    function refreshShows(k, v) {
      for (var i = 0; i < shows.length; i++) {
        if (shows[i].getAttribute('data-rx-show') === k) shows[i].textContent = v;
      }
    }
    var els = document.querySelectorAll('[data-rx-key]');
    Array.prototype.forEach.call(els, function (el) {
      var k = el.getAttribute('data-rx-key');
      var has = Object.prototype.hasOwnProperty.call(vals, k);
      var isCb = el.type === 'checkbox';
      if (isCb) {
        if (has) el.checked = vals[k] === '1'; else rx.setBool(k, el.checked);
      } else {
        if (has) el.value = vals[k]; else rx.set(k, el.value);
      }
      refreshShows(k, isCb ? (el.checked ? '1' : '0') : el.value);
      el.addEventListener('input', function () {
        var v = isCb ? (el.checked ? '1' : '0') : el.value;
        rx.set(k, v);
        refreshShows(k, v);
      });
    });
    Array.prototype.forEach.call(document.querySelectorAll('[data-rx-run]'), function (el) {
      el.addEventListener('click', function () {
        var s = el.getAttribute('data-rx-run');
        el.disabled = true;
        rx.run(s).then(function (o) {
          rx.toast((o || 'OK').slice(0, 160));
        }, function (e) {
          rx.toast(String(e.message || e).slice(0, 160));
        }).then(function () { el.disabled = false; });
      });
    });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
  else init();
})();
