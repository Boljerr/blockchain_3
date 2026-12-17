# Viešojo transporto bilietų DApp

VU BGT 4-oji praktinė užduotis. Viešojo transporto bilietų DApp su Android programėle ir .NET diegimo CLI.

| Versija | Pakeitimai |
|---|---|
| `v0.1` | Vietinis diegimas ir pirmieji automatiniai testai |
| `v0.2` | Sepolia diegimas ir papildomi testai |
| `v0.3` | Diegimo patikros komanda ir testai atmestiems ETH pervedimams |

## Modelis

### Problema

Keleiviai perka bilietus iš operatoriaus. Bilietas aktyvuojamas vieną kartą įlipant ir nuo tada galioja nustatytą laiką. Kontrolieriai skiria baudas keleiviams, neturintiems galiojančio bilieto. Pinigus laiko sutartis ir ji nusprendžia, kada jie priklauso operatoriui, o kada gali būti grąžinti keleiviui.

### Dalyviai ir teisės

| Rolė | Kas | Gali | Negali |
| --- | --- | --- | --- |
| Operatorius | Sutartį įdiegęs adresas | Pridėti arba išjungti bilietų tipus; pridėti arba pašalinti kontrolierius; nustatyti baudos dydį; užskaityti bilietus, kurių grąžinimo laikotarpis baigėsi; atšaukti baudą (apskundus); išsiimti uždirbtas lėšas | Išsiimti pinigus, kuriuos dar galima grąžinti keleiviams; aktyvuoti ar grąžinti kito asmens bilietą |
| Kontrolierius | Operatoriaus užregistruoti adresai | Patikrinti, ar keleivis turi galiojantį bilietą; skirti baudą keleiviui be galiojančio bilieto | Bausti keleivį, turintį galiojantį bilietą; liesti bet kokias lėšas |
| Keleivis | Bet kuris adresas | Pirkti bilietą; aktyvuoti savo bilietą; per grąžinimo laikotarpį grąžinti savo neaktyvuotą bilietą; mokėti savo baudas | Aktyvuoti du kartus; grąžinti bilietą po aktyvavimo ar pasibaigus laikotarpiui; mokėti ar atšaukti kito asmens baudą |

### Bilieto gyvavimo ciklas

```mermaid
stateDiagram-v2
    [*] --> Purchased: buyTicket (sumokama tiksli kaina)
    Purchased --> Active: activate (savininkas)
    Purchased --> Refunded: refund (savininkas, per grąžinimo laikotarpį)
    Active --> Expired: praeina expiresAt laikas
    Refunded --> [*]
    Expired --> [*]
```

Būsenos: `Purchased` – nupirktas, `Active` – aktyvuotas, `Refunded` – grąžintas, `Expired` – nebegalioja.

Būsena `Expired` nesaugoma. Ji išvedama iš `expiresAt` ir bloko laiko, todėl bilietui nustoti galioti nereikia jokios transakcijos.

### Baudos gyvavimo ciklas

```mermaid
stateDiagram-v2
    [*] --> Issued: issueFine (kontrolierius, keleivis neturi galiojančio bilieto)
    Issued --> Paid: payFine (nubaustas keleivis, tiksli suma)
    Issued --> Cancelled: cancelFine (operatorius, apskundus)
    Paid --> [*]
    Cancelled --> [*]
```

Būsenos: `Issued` – skirta, `Paid` – sumokėta, `Cancelled` – atšaukta.

### Taisyklės, kurias užtikrina sutartis

1. Mokėjimas turi tiksliai sutapti su bilieto kaina arba baudos suma wei vienetais.
2. Bilietą galima aktyvuoti vieną kartą, tik jo savininkui ir tik iš būsenos `Purchased`.
3. Grąžinti bilietą gali tik savininkas, tik prieš aktyvavimą ir tik kol `block.timestamp < purchasedAt + refundWindow`. Tiksliai termino sekundę grąžinti jau negalima, o operatorius gali bilietą užskaityti. `refundWindow` yra 600 s vietiniame tinkle ir 120 s Sepolia.
4. Bilieto pinigai lieka grąžintini iki tol, kol bilietas aktyvuojamas, grąžinamas arba užskaitomas. Operatoriaus pajamomis jie tampa tik aktyvavus arba užskaičius bilietą ir įskaitomi vieną kartą, net jei užskaitytas bilietas vėliau aktyvuojamas.
5. Operatorius gali išsiimti ne daugiau nei `earnedWei`. Grąžintinų pinigų išsiimti niekada negalima.
6. Kontrolierius gali nubausti keleivį tik tada, kai `hasValidTicket` grąžina `false`. Tiksliai `expiresAt` sekundę bilietas dar galioja.
7. Baudą gali sumokėti tik nubaustas keleivis ir tik kol ji yra būsenos `Issued`. Atšaukti ją gali tik operatorius ir tik kol ji yra būsenos `Issued`.
8. Kiekvienas atmestas iškvietimas baigiasi `revert` su specialia klaida (custom error) ir nekeičia sutarties būsenos.

### Sekų diagrama

Pagrindinis srautas eina nuo paruošimo per pirkimą, įlipimą ir patikrinimą iki lėšų išsiėmimo. Trys alternatyvūs blokai yra nesėkmės keliai, kuriuos parodo demonstracija.

```mermaid
sequenceDiagram
    actor O as Operatorius
    actor P as Keleivis
    actor I as Kontrolierius
    participant C as TransitTicketing

    Note over O,C: Paruošimas (.NET diegimo CLI)
    O->>C: addTicketType("Single", price, 5400)
    O->>C: addInspector(I)
    O->>C: setFineAmount(fine)

    Note over P,C: Pirkimas
    P->>C: buyTicket(typeId) + tiksli kaina
    C-->>P: TicketPurchased (būsena Purchased)

    alt Keleivis persigalvoja (per grąžinimo laikotarpį)
        P->>C: refund(ticketId)
        C-->>P: ETH grąžinami, TicketRefunded
    else Keleivis įlipa
        P->>C: activate(ticketId)
        C-->>P: TicketActivated (expiresAt)
    end

    Note over I,C: Patikrinimas transporto priemonėje
    I->>C: hasValidTicket(P) [eth_call, nemokamai]
    C-->>I: true / false

    alt Nėra galiojančio bilieto
        I->>C: issueFine(P)
        C-->>P: FineIssued
        alt Keleivis sumoka
            P->>C: payFine(fineId) + tiksli suma
            C-->>O: earnedWei padidėja, FinePaid
        else Keleivis apskundžia
            O->>C: cancelFine(fineId)
            C-->>P: FineCancelled
        end
    else Galiojantis bilietas
        I->>C: issueFine(P)
        C--xI: revert PassengerHasValidTicket
    end

    Note over O,C: Užskaitymas
    O->>C: settle(ticketId) neaktyvuotiems bilietams po laikotarpio
    O->>C: withdraw(amount, ne daugiau nei earnedWei)
    C-->>O: ETH išsiųsti, Withdrawn
```

Žingsnis po žingsnio:

1. .NET CLI su operatoriaus paskyra įdiegia sutartį ir sukuria bilietų tipus, kontrolierių bei baudos dydį dar prieš atidarant programėlę.
2. Keleivis sumoka tikslią kainą. Pinigai laikomi kaip grąžintini, dar ne uždirbti.
3. Prieš įlipdamas keleivis gali per laikotarpį grąžinti bilietą. Įlipti reiškia aktyvuoti bilietą: tai paleidžia galiojimo laikrodį, o kaina tampa operatoriaus pajamomis.
4. Kontrolierius patikrina keleivį nemokamu skaitymo iškvietimu. Bauda galima tik tada, kai sutartis patvirtina, kad galiojančio bilieto nėra.
5. Baudą arba sumoka keleivis, arba, apskundus, atšaukia operatorius.
6. Operatorius užskaito bilietus, kurių niekas neaktyvavo ir negrąžino, tada išsiima tik uždirbtas lėšas.

### Apribojimai ir prielaidos

- Sutartis nemato, kas fiziškai yra transporto priemonėje. Ji pasitiki kontrolieriaus sprendimu, kuris adresas priklauso priešais jį esančiam keleiviui (programėlėje adresas rodomas kaip QR kodas).
- Aktyvavimas yra paties keleivio veiksmas. Keleivis galėtų aktyvuoti bilietą tik pamatęs kontrolierių. Tai žinoma savarankiškai žymimų bilietų silpnybė, o bauda veikia kaip atgrasymo priemonė.
- Jei keleivis bilieto niekada neaktyvuoja, pinigai lieka grąžintini, kol baigiasi laikotarpis. Po to operatorius juos užskaito kaip pajamas, o keleivis vis tiek gali bilietą aktyvuoti ir važiuoti.
- Jei kontrolierius skiria klaidingą baudą, vienintelis sprendimas yra operatoriaus atšaukimas. Ginčų sprendimo proceso grandinėje nėra.
- Laikas imamas iš `block.timestamp`, kurį validatorius gali paslinkti keliomis sekundėmis. Bilietams, matuojamiems minutėmis ar valandomis, tai nereikšminga.
- Bilietų negalima perleisti kitiems.

### Skirtumai nuo bazinio modelio

| Bazinis pirkimo ir pristatymo modelis | Mūsų modelis |
| --- | --- |
| Pardavėjas, pirkėjas, kurjeris | Operatorius, keleivis, kontrolierius su skirtingomis teisėmis |
| Vienas užsakymas su viena būsenų mašina | Daug kelių tipų bilietų ir atskira baudų būsenų mašina |
| Atšaukimas, kol pardavėjas nepatvirtino | Grąžinimas tik per laiko langą; jam pasibaigus, užskaitymas |
| Pristatymą patvirtina žmonės | Galiojimas išvedamas iš laiko (`expiresAt`), kontrolieriai jį tikrina grandinėje |
| Jokių nuobaudų | Bauda skiriama tik sutarčiai patvirtinus, kad galiojančio bilieto nėra; apskundus bauda atšaukiama |
| Mokėjimas išmokamas patvirtinus | Pajamos skaičiuojamos aktyvuojant arba užskaitant; grąžintinų pinigų išsiimti niekada negalima |

### Projektiniai sprendimai

| Sprendimas | Svarstyta alternatyva | Kodėl pasirinkome |
| --- | --- | --- |
| Tik tikslus mokėjimas | Priimti permoką ir grąžinti grąžą | Nelieka likučių; paprastesnė apskaita ir testai |
| Kaina tampa pajamomis aktyvuojant arba užskaitant | Pajamos pirkimo metu | Išlaikomas grąžinimo pažadas; balanso invariantą galima įrodyti |
| Būsena `Expired` išvedama iš laiko | Saugoti `Expired` atskira transakcija | Nereikia nei prižiūrinčio proceso (keeper), nei papildomos transakcijos; būsena negali pasenti |
| `validUntil` kiekvienam keleiviui | Ciklas per visus keleivio bilietus | Patikrinimo prieš baudą kaina pastovi, todėl gas nedidėja augant istorijai |
| Grąžinimas mokamas tiesiai kvietėjui, taikant checks-effects-interactions ir apsaugą nuo pakartotinio įėjimo (reentrancy guard) | „Pull“ šablonas su atskiru atsiėmimu | Keleiviui reikia vieno veiksmo; gavėjas visada `msg.sender` |
| Bilietų negalima perleisti | Perleidžiami bilietai | Aktyvuoto bilieto negalima perduoti kitam asmeniui patikrinimo metu |
| Operatorius užskaito pasenusius bilietus | Lėšos laukia amžinai | Pinigai neįstringa, jei keleivis niekada neaktyvuoja bilieto |

## Įrankių palyginimas

| Užduoties pavyzdyje | Projekte | Paskirtis |
|---|---|---|
| Hardhat kompiliavimas ir testai | Forge | Sukuria ABI ir baitinį kodą, vykdo Solidity testus. |
| Hardhat vietinis mazgas | Anvil | Paleidžia vietinį tinklą su testinėmis paskyromis. |
| ethers.js | Nethereum (.NET) | Diegia sutartį, laukia kvitų ir skaito duomenis per RPC. |

## Paleidimas

Naudojami .NET SDK 11.0.100, Nethereum 7.0.0, Foundry 1.10.1 ir Solidity 0.8.39. Komandas vykdykite iš projekto šaknies. [SDK nustatymai](global.json) · [Foundry nustatymai](foundry.toml)

```sh
dotnet restore
forge build
```

### Vietinis tinklas

Pirmame terminale paleiskite Anvil. RPC adresas `http://127.0.0.1:8545`, tinklo ID `31337`.

```sh
anvil --host 127.0.0.1 --port 8545 --chain-id 31337 --hardfork prague
```

Anvil paruošia vietines paskyras su testiniais ETH. Operatorius yra #0, kontrolierius #1, keleiviai #2 ir #3. Palikite Anvil veikiantį ir antrame terminale paleiskite diegimą. [Anvil dokumentacija](https://www.getfoundry.sh/anvil/index.html#default-accounts)

```sh
dotnet run --project src/TransitTicketing.Cli -- deploy-local
dotnet run --project src/TransitTicketing.Cli -- check-deployment local
```

Paleidus Anvil iš naujo, pakartokite `deploy-local` ir atnaujinkite `deployment.json`. Grąžinimo terminą po pirkimo galima patikrinti komanda `dotnet run --project src/TransitTicketing.Cli -- advance-time 601`.

### Sepolia

Tinklo ID `11155111`. Numatytasis RPC adresas `https://ethereum-sepolia-rpc.publicnode.com`. Demonstracijai naudotos šios viešosios paskyros.

| Paskyra | Viešasis adresas |
|---|---|
| Operatorius | `0x3996E385d7266199Ac9F59635e831539D4191671` |
| Kontrolierius | `0xdECd73F639DD8E5C117B77f6AC97CF114d260d41` |
| Keleivis A | `0xED85631Da9D5117B745D0fF263Da6506d5095b9E` |
| Keleivis B | `0xA7ea677b64471194ECaf5dcb5B42b54Ff475f063` |
| Finansavimo piniginė | `0x7471730a98b131D1D0C27541c2b5CC8113ee9B8d` |

Papildykite naudojamas paskyras Sepolia ETH. Diegimui importuokite operatorių, o gas scenarijui papildomai importuokite kontrolierių ir vieną keleivį.

```powershell
cast wallet import transit-sepolia-operator --interactive
# Tik gas scenarijui
cast wallet import transit-sepolia-inspector --interactive
cast wallet import transit-sepolia-passenger --interactive
```

#### Diegimas

Įveskite kontrolieriaus adresą ir operatoriaus piniginės failo slaptažodį.

```powershell
$keystores = Join-Path $env:USERPROFILE '.foundry\keystores'
$inspectorAddress = Read-Host 'Kontrolieriaus viešasis adresas'
dotnet run --project src/TransitTicketing.Cli -- deploy-sepolia "$keystores\transit-sepolia-operator" $inspectorAddress
dotnet run --project src/TransitTicketing.Cli -- check-deployment sepolia
```

#### Gas analizė

Komanda sukuria atskirą diegimą ir išveda matavimus terminale.

```powershell
dotnet run --project src/TransitTicketing.Cli -- gas-scenario --sepolia "$keystores\transit-sepolia-operator" "$keystores\transit-sepolia-inspector" "$keystores\transit-sepolia-passenger"
```

Sepolia matavimai atlikti 2026-12-16 su versija `170aa3f`. Diegimo blokas `12352018`, bilietas 0,001 ETH ir 5 min., grąžinimo langas 600 s, bauda 0,01 ETH. [Matavimų sutartis](https://sepolia.etherscan.io/address/0x159a286ec125336408999a026df03aafb7f809c6) · [Diegimo kvitas](https://sepolia.etherscan.io/tx/0x8b42d06cfc5804a36dc078f54f1c8a78a55df3d97d7dd1ac9e0ecc7ea9f2ef1d)

| Veiksmas | Keičiami duomenys | `gasUsed` | `effectiveGasPrice` (wei/gas) | Kvitas |
|---|---|---:|---:|---|
| Pridėti tipą (`addTicketType`) | Įrašomas bilieto tipas, kaina ir galiojimo trukmė | 461 912 | 164 838 | [Kvitas](https://sepolia.etherscan.io/tx/0xd11fde6b5b176ad9251f8cd7a86c102408142290a231f731ffbfa044191f0476) |
| Pirmas pirkimas (`buyTicket`) | Sukuriamas bilietas #0 ir įrašoma grąžintina suma | 696 725 | 173 817 | [Kvitas](https://sepolia.etherscan.io/tx/0xc24c0cf081293bf0541b22635016ca0e000eb14bf5fe3fc355712c91b866f72a) |
| Antras pirkimas (`buyTicket`) | Sukuriamas bilietas #1 ir padidinama grąžintina suma | 510 885 | 168 593 | [Kvitas](https://sepolia.etherscan.io/tx/0x4b7de98aa94dd52c8c6b1b2a402c058886333ffe176ceff0a2370b9337fdd799) |
| Grąžinti bilietą (`refund`) | Bilietas #1 pažymimas grąžintu ir pervedama jo kaina | 62 099 | 164 467 | [Kvitas](https://sepolia.etherscan.io/tx/0xb033156f46ae933e960e7d3eb4fed5790a1ec5714273e368adaa930bffd2cc2d) |
| Skirti baudą (`issueFine`) | Sukuriamas baudos įrašas ir papildomas keleivio baudų sąrašas | 689 027 | 158 771 | [Kvitas](https://sepolia.etherscan.io/tx/0xa143d7cac30503477317ff0a3855791c9e87295cf715a61eae6d7a685e16de1a) |
| Sumokėti baudą (`payFine`) | Bauda pažymima sumokėta ir įskaitomos pajamos | 153 280 | 161 329 | [Kvitas](https://sepolia.etherscan.io/tx/0xa7876a0ca024c15d612adab0acd63bca1612a68ba9555f00d5c784ff637bc255) |
| Aktyvuoti bilietą (`activate`) | Nustatomas bilieto #0 galiojimas ir įskaitomos pajamos | 168 269 | 158 668 | [Kvitas](https://sepolia.etherscan.io/tx/0x5b5700ea4c9270f0e4587fe469243c59e0262b2b27f844657f94f3a46fc2e0e9) |
| Išsiimti pajamas (`withdraw`) | Sumažinamos sukauptos pajamos ir lėšos pervedamos operatoriui | 41 613 | 155 841 | [Kvitas](https://sepolia.etherscan.io/tx/0x856518ce8d3f4e30ecf62a8ee08759c641d56ffdfc374936e68b5e69a9838942) |

Antras pirkimas sunaudojo 185 840 mažiau gas, nes bilietų sąrašas ir grąžintina suma jau buvo įrašyti. Baudos skyrimas sukuria įrašą, o mokėjimas jį atnaujina.

**Pirmo pirkimo tinklo mokestis** pagal kvitą yra `gasUsed × effectiveGasPrice = 696 725 × 173 817 = 121 102 649 325 wei`, arba **0,000000121102649325 ETH**. Bilieto kaina buvo **0,001 ETH**. [Pirkimo kvitas](https://sepolia.etherscan.io/tx/0xc24c0cf081293bf0541b22635016ca0e000eb14bf5fe3fc355712c91b866f72a)

**`eth_call` ir `activate`.** `hasValidTicket` tik skaito būseną be transakcijos ir mokesčio. Rezultatas buvo `false` bloke `12352026` ir `true` bloke `12352027`. Pasirašyta `activate(0)` transakcija pakeitė bilieto būseną ir sunaudojo **168 269 gas**. [Aktyvavimo kvitas](https://sepolia.etherscan.io/tx/0x5b5700ea4c9270f0e4587fe469243c59e0262b2b27f844657f94f3a46fc2e0e9)

### Android paruošimas

- **`localDebug`**. Nukopijuokite `out/local/deployment.json` į `android/app/src/local/assets/` ir paleiskite `adb reverse tcp:8545 tcp:8545`. Į MetaMask importuokite Anvil raktus vietiniam bandymui.
- **`sepoliaDebug`**. Nukopijuokite `out/sepolia/deployment.json` į `android/app/src/sepolia/assets/` ir įrašykite `SEPOLIA_RPC_URL` į `android/local.properties`.

Faile `android/local.properties` nustatykite `REOWN_PROJECT_ID`. MetaMask pasirinkite tą patį tinklą ir demonstracinę paskyrą. Android adresą ir tinklo ID gauna iš `deployment.json`, o ABI aprašyta [Abi.kt](android/app/src/main/java/lt/vu/transitticket/chain/Abi.kt).

## Android programėlė

Kotlin ir Jetpack Compose programėlė, skirta Android 8.0 ir naujesnei versijai. Sutarties būseną ji skaito tiesiai iš RPC mazgo per web3j, o transakcijas pasirašo MetaMask mobile per Reown AppKit (WalletConnect).

### Ekranai ir sutarties funkcijos

Rolę programėlė nustato iš `operator()` ir `isInspector(account)` prisijungus, į ją sugrįžus ir po kiekvienos transakcijos. Skirtukų slėpimas yra tik patogumas, nes teises kiekvieną kartą tikrina sutartis.

| Ekranas | Rolė | Rodo | Mygtukas → funkcija |
| --- | --- | --- | --- |
| Antraštė | Visi | Adresas, ETH likutis, rolė, tinklas ir ryšio būsena | Connect MetaMask, Disconnect (piniginės veiksmai) |
| Buy | Keleivis | Parduodami bilietų tipai, kaina, trukmė | Buy → `buyTicket` |
| My tickets | Keleivis | Būsena, galiojimo ir grąžinimo laikas, adreso QR kodas | Activate → `activate`; Refund → `refund` |
| Fines | Keleivis | Baudos, sumos ir būsenos | Pay → `payFine` |
| Inspect | Kontrolierius | Įvestas arba nuskenuotas adresas ir patikros rezultatas | Check → `hasValidTicket` (nemokamas skaitymas); Issue fine → `issueFine` |
| Ticket types | Operatorius | Visi bilietų tipai | Add type → `addTicketType`; On sale → `setTicketTypeActive` |
| Staff & fines | Operatorius | Kontrolieriai, baudos dydis, skirtos baudos | Add → `addInspector`; Remove → `removeInspector`; Save → `setFineAmount`; Cancel fine → `cancelFine` |
| Funds | Operatorius | Uždirbtos ir grąžintinos lėšos, užskaitomi bilietai | Settle → `settle`; Withdraw → `withdraw` |

### Ekrano nuotraukos

Nuotraukos padarytos Pixel 9 Pro XL emuliatoriuje (Android 15). Jose matyti Sepolia [matavimų sutarties](https://sepolia.etherscan.io/address/0x159a286ec125336408999a026df03aafb7f809c6) būsena tikruose blokuose nuo `12352023` iki `12352027`, todėl likučiai, bilietai, baudos ir `activate` kvitas yra tikri. Paskyra nustatyta testinėje programėlės kopijoje tiesiogiai, be MetaMask, todėl pats pasirašymas nuotraukose nerodomas. Planšetės vaizdas gautas tame pačiame emuliatoriuje nustačius 1600×2560 px ir 320 dpi ekraną. Gulsčia padėtis, tamsi tema ir dvigubas šrifto dydis patikrinti rankiniu būdu.

| Keleivis: Buy | Keleivis: nupirkti bilietai | Keleivis: aktyvus bilietas | Keleivis: adreso QR |
| --- | --- | --- | --- |
| <img src="docs/screenshots/01-passenger-buy.png" width="200" alt="Bilietų pirkimas"> | <img src="docs/screenshots/02-passenger-tickets-purchased.png" width="200" alt="Nupirkti bilietai su grąžinimo laiku"> | <img src="docs/screenshots/03-passenger-tickets-active.png" width="200" alt="Aktyvus ir grąžintas bilietai"> | <img src="docs/screenshots/04-passenger-qr.png" width="200" alt="Keleivio adreso QR kodas"> |

| Keleivis: bauda | Kontrolierius: bilietas galioja | Kontrolierius: bilieto nėra | Operatorius: bilietų tipai |
| --- | --- | --- | --- |
| <img src="docs/screenshots/05-passenger-fines.png" width="200" alt="Nesumokėta bauda"> | <img src="docs/screenshots/06-inspector-valid.png" width="200" alt="Patikra: bilietas galioja"> | <img src="docs/screenshots/07-inspector-no-ticket.png" width="200" alt="Patikra: bilieto nėra, galima skirti baudą"> | <img src="docs/screenshots/08-operator-ticket-types.png" width="200" alt="Bilietų tipai"> |

| Operatorius: kontrolieriai | Operatorius: baudos | Operatorius: lėšos | Pirkimo patvirtinimas |
| --- | --- | --- | --- |
| <img src="docs/screenshots/09-operator-staff.png" width="200" alt="Kontrolieriai ir baudos dydis"> | <img src="docs/screenshots/10-operator-staff-fines.png" width="200" alt="Skirtos baudos su atšaukimu"> | <img src="docs/screenshots/11-operator-funds.png" width="200" alt="Uždirbtos ir grąžintinos lėšos"> | <img src="docs/screenshots/12-confirm-buy.png" width="200" alt="Pirkimo patvirtinimo langas"> |

| Patvirtinta transakcija | Planšetė: bilietai | Planšetė: lėšos |
| --- | --- | --- |
| <img src="docs/screenshots/13-tx-confirmed.png" width="200" alt="Patvirtinta activate transakcija su gas kiekiu"> | <img src="docs/screenshots/14-tablet-passenger-tickets.png" width="300" alt="Planšetėje bilietai dviem stulpeliais"> | <img src="docs/screenshots/15-tablet-operator-funds.png" width="300" alt="Planšetėje šoninė navigacija"> |

### Transakcijos eiga

1. **Simuliacija.** Tas pats iškvietimas atliekamas per `eth_call`. Jei sutartis jį atmestų, priežastis parodoma dar neatidarius piniginės.
2. **Pasirašymas.** MetaMask gauna `eth_sendTransaction`. Atmetus rodoma „Cancelled in MetaMask. Nothing was sent.“
3. **Laukimas.** Programėlė iki 2 minučių laukia kvito ir rodo transakcijos maišą (hash).
4. **Atnaujinimas.** Ekranas iš naujo perskaito sutarties būseną, o ne spėja ją pats.

### Programėlės paleidimas

Reikia Android Studio 2026.2.2 arba naujesnės, nes projektas naudoja Android Gradle Plugin 9.5.3, taip pat Android SDK 37.1 ir telefono arba emuliatoriaus su MetaMask. [Versijų suderinamumas](https://developer.android.com/build/releases/about-agp)

1. Įdiekite sutartį ir nukopijuokite `deployment.json`, kaip aprašyta skyriuje [Android paruošimas](#android-paruošimas).
2. Sukurkite projektą svetainėje [dashboard.reown.com](https://dashboard.reown.com) ir į `android/local.properties` įrašykite jo ID. Šio failo nekelkite į Git.

   ```properties
   REOWN_PROJECT_ID=jūsų_projekto_id
   SEPOLIA_RPC_URL=https://ethereum-sepolia-rpc.publicnode.com
   ```

3. Vietiniam tinklui vykdykite `adb reverse tcp:8545 tcp:8545` ir MetaMask pridėkite tinklą: RPC `http://127.0.0.1:8545`, ID `31337`, valiuta ETH. Emuliatorių paleidus iš naujo, `adb reverse` pakartokite.
4. Android Studio atidarykite aplanką `android` (ne projekto šaknį), pasirinkite variantą `localDebug` arba `sepoliaDebug` ir spauskite **Run**. Tą patį galima padaryti iš komandinės eilutės su JDK 21:

```sh
cd android
./gradlew :app:installLocalDebug
```

Sistemoje Windows naudokite `.\gradlew.bat`. Vietinis tinklas programėlėje vadinasi „Hardhat Local“, nors mazgą paleidžia Anvil.

### Android testai

```sh
forge build
cd android
./gradlew :app:testLocalDebugUnitTest
```

| Testai | `v0.2` | `v0.3` | Ką tikrina |
|---|---:|---:|---|
| `ContractErrorsTest` | 6 | 6 | Sutarties klaidų iškodavimą ir ar programėlė žino visas ABI klaidas |
| `EthTest` | 5 | 6 | ETH ir wei konvertavimą, adreso kontrolinę sumą, trukmės formatą |
| `WalletSessionTest` | – | 2 | Ar sesija be tinkamo adreso laikoma neprisijungusia |

ABI testui reikia `forge build` rezultato. Be jo šis testas praleidžiamas.

### Žinomi apribojimai

- WalletConnect sesijoje yra tik vienas programėlės tinklas, o MetaMask mobile tokioje sesijoje neleidžia jo perjungti. Todėl klaidingo tinklo ekrano bandant su MetaMask iškviesti nepavyko.
- Piniginės ryšiui reikia interneto net ir naudojant vietinį tinklą, nes WalletConnect veikia per tarpinį serverį.

## Backend testai ir v0.3 palyginimas

```sh
forge test
dotnet test
forge coverage --report summary
```

| Patikra | `v0.2` | `v0.3` |
|---|---:|---:|
| Praėję Forge testai | 15 | 17 |
| Praėję xUnit testai | 1 | 9 |
| Instrukcijų padengimas | 161 / 167 (96,41 %) | 162 / 167 (97,01 %) |
| Šakų padengimas | 24 / 30 (80,00 %) | 25 / 30 (83,33 %) |

`v0.2` (`bd34330`) ir `v0.3` (`170aa3f`) sutartys praeina abu naujus atmestų ETH pervedimų testus.

## v0.3 patobulinimai

| Autorius | DI modelis | Pasiūlymas | Sprendimas | Priežastis ir patikra |
|---|---|---|---|---|
| Ignas Šimaitis | GPT-6 (OpenAI Codex) | Pridėti `check-deployment` | Priimta | Išbandyta Anvil ir Sepolia. Aptinka trūkstamą failą, netinkamą tinklą ir pasenusį adresą. |
| Ignas Šimaitis | GPT-6 (OpenAI Codex) | Papildyti testus | Priimta | Forge tikrina apskaitą po atmesto pervedimo. xUnit tikrina diegimo duomenis. |
| Ignas Šimaitis | GPT-6 (OpenAI Codex) | Optimizuoti `Fine` ir pridėti `settleMany` | Atmesta | Reikėtų keisti sutarties baitinį kodą ir diegti iš naujo. |
| Aivaras | Claude Opus 5.5 (Claude Code) | Tuščią AppKit adresą laikyti neprisijungusia pinigine | Priimta | AppKit grąžina `""`, kai sesijoje nėra pasirinkto tinklo paskyros. Su `v0.2` elgsena nepraeina 1 iš 2 `WalletSessionTest` testų, su `v0.3` praeina abu. |
| Aivaras | Claude Opus 5.5 (Claude Code) | Siūlyti `settle` ir tiksliai termino sekundę | Priimta | Sutartis tai leidžia, bet `v0.2` programėlė bilietą parodydavo sekunde vėliau. Išbandyta emuliatoriuje su imituotu mazgu. |
| Aivaras | Claude Opus 5.5 (Claude Code) | Išlaikyti rolę, kai mazgas laikinai nepasiekiamas | Priimta | `v0.2` tokiu atveju operatorių ir kontrolierių rodė kaip keleivį. Pataisyta `AppViewModel`, automatinio testo nėra. |

## Indėliai

| Narys | Indėlis |
|---|---|
| Ignas Šimaitis | .NET CLI, vietinis ir Sepolia diegimas, sutarties įgyvendinimas |
| Aivaras | Android programėlė, MetaMask integracija, naudotojo sąsaja, sutarties idėja ir įgyvendinimas |

## DI naudojimas

`v0.3` pasiūlymai ir jų patikra pateikti skyriuje [v0.3 patobulinimai](#v03-patobulinimai).

## Šaltiniai

- [Solidity saugumo rekomendacijos](https://docs.soliditylang.org/en/latest/security-considerations.html)
- [Foundry](https://www.getfoundry.sh/) ir [Nethereum](https://docs.nethereum.com/) dokumentacija
- [Reown AppKit Android](https://docs.reown.com/appkit/android/core/installation) ir [web3j](https://docs.web3j.io/) dokumentacija
- [EIP-55](https://eips.ethereum.org/EIPS/eip-55) (adreso kontrolinė suma) ir [EIP-1193](https://eips.ethereum.org/EIPS/eip-1193) (piniginės klaidų kodai)
- [Compose prisitaikanti navigacija](https://developer.android.com/develop/ui/compose/layouts/adaptive/build-adaptive-navigation)
- [ZXing Android Embedded](https://github.com/journeyapps/zxing-android-embedded) (QR kodų skaitymas)
