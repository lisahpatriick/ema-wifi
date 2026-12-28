# EMA WiFi (Java)

Captive portal ya EMA WiFi. Server imeandikwa kwa Java ya kawaida bila library za nje, na ukurasa wa mteja unatumia HTML, CSS na JavaScript.

## Mahitaji

- JDK 17 au mpya zaidi.

## Kuendesha kwenye Windows

Baada ya kusakinisha JDK 17 au mpya zaidi, bofya mara mbili `run.bat`. Script huanza kutafuta port kutoka `8081` na kuchagua inayofuata iliyo huru. Tumia anwani itakayoonekana kwenye dirisha jeusi. Au fungua PowerShell kwenye folda ya mradi:

```powershell
javac --add-modules jdk.httpserver -d out src/main/java/ema/wifi/PortalServer.java
java --add-modules jdk.httpserver -cp out ema.wifi.PortalServer
```

Ukiendesha amri za PowerShell hapo juu, default ni `http://localhost:8080/`. Port ya kuanzia inaweza kubadilishwa kwa kuweka environment variable `PORT` kabla ya kuwasha server.

Kwenye kompyuta hii Java/JDK haijapatikana kwenye PATH, hivyo server haiwezi kuendeshwa hapa mpaka JDK isakinishwe.

## API

- `GET /api/packages` — hutoa vifurushi.
- `POST /api/checkout` — hukagua kifurushi na namba ya simu. Kwa sasa hurudisha hali ya malipo kutokuwa tayari; haitoi madai ya malipo yaliyokamilika.
- `GET /portal` — ukurasa ambao router inaweza kutumia kama captive portal redirect.

Vifurushi na bei zake viko kwenye `PortalServer.java` kwenye orodha ya `PACKAGES`: TSh 500/masaa 12, TSh 1,000/masaa 24, na TSh 10,000/siku 30. Checkout inaruhusu kuchagua HaloPesa, M-Pesa, Airtel Money, Mixx by Yas au T-Pesa. Pesa zinakusudiwa kuingia kwenye HaloPesa ya mmiliki baada ya gateway kuthibitishwa na kuunganishwa.

## Kuunganisha huduma halisi

Ili portal ijitokeze kwa mteja, router lazima iwe na captive portal/HotSpot na ielekezwe kwenye `http://HOST-YA-SERVER:8080/portal`. Server lazima iwe kwenye kompyuta inayowaka muda wote au hosting inayofikika kwa mteja; `localhost` ya kompyuta ya msimamizi haitafikika kwenye simu za wateja. Router nyingine za nyumbani hazina uwezo wa captive portal, hivyo model yake inahitajika kuthibitisha kama router ya ziada itahitajika.

Ili STK Push ithibitishwe na mteja aruhusiwe kwenye WiFi moja kwa moja, tunahitaji akaunti/credentials za gateway ya malipo na aina pamoja na mipangilio ya router inayosimamia captive portal. Callback ya malipo inahitaji URL ya HTTPS inayofikika kutoka gateway. Bila uthibitisho wa malipo, mfumo hautawasha huduma.
