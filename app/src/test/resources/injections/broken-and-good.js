(function () {
var eb = {
  whenReady: function (needsDom, fn) {
    if (!needsDom || document.readyState !== 'loading') fn();
    else document.addEventListener('DOMContentLoaded', fn);
  },
  source: function (text) { return document.documentElement.outerHTML.indexOf(text) >= 0; },
  css: function (text) {
    var style = document.createElement('style');
    style.setAttribute('data-industrialkioskbrowser', '');
    style.textContent = text;
    (document.head || document.documentElement).appendChild(style);
  },
  js: function (text) {
    try { (0, eval)(text); } catch (e) { console.error('Industrial Kiosk Browser injection failed', e); }
  },
  html: function (text, position) {
    eb.whenReady(true, function () {
      var template = document.createElement('template');
      template.innerHTML = text;
      var fragment = template.content;
      fragment.querySelectorAll('script').forEach(function (old) {
        var script = document.createElement('script');
        script.textContent = old.textContent;
        old.replaceWith(script);
      });
      if (position === 'head') document.head.appendChild(fragment);
      else if (position === 'bodyStart') document.body.insertBefore(fragment, document.body.firstChild);
      else document.body.appendChild(fragment);
    });
  }
};
try {
if (window === window.top && new RegExp("/pick/.++").test(location.href)) eb.whenReady(false, function () {
  if (!(true)) return;
  eb.css("broken{}");
});
} catch (e) { console.error('Industrial Kiosk Browser injection failed', e); }
try {
if (window === window.top && new RegExp("/PICK/", "i").test(location.href)) eb.whenReady(false, function () {
  if (!(true)) return;
  eb.css("good{}");
});
} catch (e) { console.error('Industrial Kiosk Browser injection failed', e); }
try {
if (window === window.top && true) eb.whenReady(false, function () {
  if (!(true)) return;
  eb.js("throw new Error('broken script')");
});
} catch (e) { console.error('Industrial Kiosk Browser injection failed', e); }
try {
if (window === window.top && location.href.indexOf("/pick/") >= 0) eb.whenReady(false, function () {
  if (!(true)) return;
  eb.js("window.lastBlock = true;");
});
} catch (e) { console.error('Industrial Kiosk Browser injection failed', e); }
})();
