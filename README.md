# Manuel Delebos WiFi (Java)

Captive portal ya Manuel Delebos WiFi. Server imeandikwa kwa Java ya kawaida bila library za nje, na ukurasa wa mteja unatumia HTML, CSS na JavaScript.

## Picha za mwanzo

Picha saba za matangazo ya WiFi (`assets/wifi-1.svg` hadi `assets/wifi-7.svg`) zimejumuishwa na hubadilika kila sekunde 4.5. Background ya kijani mpauko ipo kwenye `assets/wifi-background.svg`. Picha hizi zinaweza kubadilishwa kwa picha zako bila kuhitaji huduma ya nje.

Kiungo cha `Help / Phone No` kwenye footer hufungua `/help`, ambako mteja anaweza kupiga simu, kuwasiliana kwa WhatsApp au kufungua programu ya SMS.
Mteja na msimamizi wanaweza kubadili kati ya Kiswahili na English kupitia menyu ya lugha iliyo juu kulia; chaguo huhifadhiwa kwenye kivinjari.

## Mahitaji

- JDK 17 au mpya zaidi.

## Kuendesha kwenye Windows

Baada ya kusakinisha JDK 17 au mpya zaidi, bofya mara mbili `run.bat`. Haitaomba password; itawasha server kwenye port `8081` au port inayofuata iliyo huru. Tumia anwani itakayoonekana kwenye dirisha jeusi. Fungua admin kwenye kompyuta inayoendesha server: `http://localhost:8081/admin` (badilisha port ikiwa server imeonyesha nyingine). Mara ya kwanza, sajili jina na password binafsi yenye angalau herufi 12; hifadhi password hiyo kwa usalama.

```powershell
javac --add-modules jdk.httpserver -d out src/main/java/ema/wifi/PortalServer.java
java --add-modules jdk.httpserver -cp out ema.wifi.PortalServer
```

Java ikiwashwa moja kwa moja, port ya kawaida ni `8080`; unaweza kubadilisha port kwa kuweka `PORT`. Admin inapatikana kwenye kompyuta ya server pekee.

## API

- `GET /api/packages` — hutoa vifurushi.
- `POST /api/checkout` — huhifadhi simu ya mteja na ombi linalosubiri uhakiki; kumbukumbu ya muamala ni hiari. Mteja anatakiwa kulipa kwanza TSh 500/1,000/10,000 kwa HaloPesa `0625 361 938`, jina Emanuel Justine Mkimbo.
- `POST /api/customer/service` — hutafuta ombi kwa namba ya simu na, ikiwa imetolewa, kumbukumbu ya muamala; bila kumbukumbu hutoa ombi la mwisho la simu hiyo.
- `GET /api/admin/setup` — huonyesha kama usajili wa mmiliki umekamilika; localhost pekee.
- `POST /api/admin/register` — usajili wa mmiliki wa mara moja kwa password binafsi; localhost pekee.
- `POST /api/admin/login` na `POST /api/admin/logout` — kuingia na kutoka; login hutoa session token ya muda.
- `GET /api/admin/payments` — huonyesha maombi; inahitaji session token ya admin.
- `POST /api/admin/payments/{id}/confirm` au `/reject` — hubadilisha hali baada ya admin kukagua HaloPesa.
- `GET /api/admin/dashboard` na `/api/admin/customers` — takwimu na orodha ya namba za wateja waliowasilisha maombi; zinahitaji session token.
- `GET /api/admin/users` na `POST /api/admin/users` — kuona na kuongeza akaunti za Admin; Owner pekee ndiye anayeruhusiwa.
- `GET /api/status` — huonyesha ikiwa SMS, router na gateway zimeunganishwa.
- `GET /health` — ukaguzi wa afya wa server.
- `GET /portal` — ukurasa ambao router inaweza kutumia kama captive portal redirect.
- `GET /help` — ukurasa wa msaada wenye chaguo la simu, WhatsApp na SMS.
- `GET /checkout?package={id}` — ukurasa wa kuchagua malipo ya simu au kuwasiliana kupanga malipo ya cash.
- `GET /my-service` — ukurasa wa mteja wa kuangalia maendeleo ya ombi lake.

Maombi huhifadhiwa kwenye `data/payment-requests.tsv` ambayo haijawekwa kwenye Git. Usisambaze faili hii; ina namba za simu na kumbukumbu za miamala. Kuthibitisha kwenye admin kunaweka hali kuwa imelipwa, lakini hakuwashi WiFi moja kwa moja; msimamizi bado anahitaji kuruhusu kifaa kwenye router.

Dashboard inafunguliwa kupitia kiungo cha Admin chini ya ukurasa au `/admin`. Mmiliki hujisajili mara moja kwa jina na password yake binafsi; password huhifadhiwa kama PBKDF2 hash kwenye `data/admin-owner.txt`, si maandishi ya kawaida. Owner anaweza kuongeza Admin wengine, kila mmoja akiwa na password yake tofauti; Admin wa kawaida hawezi kuongeza akaunti. Session za dashboard hudumu hadi saa 8 na zinaisha server ikiwashwa upya. Orodha ya wateja inatokana na maombi ya malipo, si orodha ya vifaa vilivyounganishwa—router API bado haijaunganishwa.

Mteja akichagua kifurushi anaelekezwa kwenye ukurasa wa malipo wenye chaguo la HaloPesa au cash. Kwa cash, ukurasa hutoa simu, WhatsApp na SMS za kuwasiliana na msimamizi; haumfungulii ombi la malipo la mtandaoni. PIN ya HaloPesa haiombwi wala kuhifadhiwa: mteja aingize PIN ndani ya app/USSD rasmi ya HaloPesa pekee. Baada ya kulipa, anaweza kuwasilisha namba yake na kumbukumbu ya muamala (hiari) kwa uhakiki wa msimamizi.

Mteja anaweza kufungua `Angalia huduma yangu` kwenye ukurasa wa mwanzo na kutafuta kwa namba ya simu aliyotumia kulipa. Kumbukumbu ya HaloPesa ni hiari; akiiacha wazi, mfumo huonyesha ombi la mwisho la namba hiyo. Kuweka kumbukumbu husaidia kuchagua ombi mahsusi, na humrahisishia Admin kulinganisha malipo. Hali ya router haiwezi kuthibitishwa hadi router itoe taarifa ya muunganisho kwa mfumo.

SMS hazitumwi kwa sasa kwa sababu huduma ya SMS haijaunganishwa. Ombi linalosubiri si uthibitisho wa malipo.

## Kuunganisha huduma halisi

Vifurushi na bei zake viko kwenye `PortalServer.java` kwenye orodha ya `PACKAGES`: TSh 500/masaa 12, TSh 1,000/masaa 24, na TSh 10,000/siku 30.

Ili portal ijitokeze kwa mteja, router lazima iwe na captive portal/HotSpot na ielekezwe kwenye `http://HOST-YA-SERVER:8081/portal`. Server lazima iwe kwenye kompyuta inayowaka muda wote au hosting inayofikika kwa mteja; `localhost` ya kompyuta ya msimamizi haitafikika kwenye simu za wateja. Router nyingine za nyumbani hazina uwezo wa captive portal, hivyo model yake inahitajika kuthibitisha kama router ya ziada itahitajika.

## Webhook za SMS na router

Hakuna API key ya SMS au router iliyojumuishwa kwa usalama. Weka endpoint na Authorization kwa environment variables pekee, usiweke secrets kwenye Git:

```powershell
$env:SMS_WEBHOOK_URL = "https://sms-provider.example/send"
$env:SMS_WEBHOOK_AUTH = "Bearer ...API_KEY..."
$env:ROUTER_WEBHOOK_URL = "https://router-api.example/authorize"
$env:ROUTER_WEBHOOK_AUTH = "Bearer ...ROUTER_TOKEN..."
java --add-modules jdk.httpserver -cp out ema.wifi.PortalServer
```

SMS webhook inapokea eventi ya `sms.send`. Router webhook inapokea eventi ya `payment.confirmed`. Provider au router hupokea payload kupitia HTTP POST na `Content-Type: application/json`.

## Africa's Talking

SMS ya uthibitisho ya Africa's Talking imeunganishwa na code. Weka username na API key kama environment variables:

```powershell
$env:AFRICAS_TALKING_USERNAME = "sandbox"
$env:AFRICAS_TALKING_API_KEY = "weka-api-key-salama"
$env:AFRICAS_TALKING_SENDER_ID = "" # Usiweke au tumia alphanumeric Sender ID iliyothibitishwa
java --add-modules jdk.httpserver -cp out ema.wifi.PortalServer
```

Kwa sandbox, tumia username `sandbox` na API key ya sandbox. Kwa uzalishaji, tumia username ya akaunti na Sender ID iliyothibitishwa. Key haipaswi kuwekwa kwenye Git au kwenye code.
