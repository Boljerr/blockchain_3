# Viešojo transporto bilietų DApp

Solidity išmanioji sutartis, kuri parduoda, aktyvuoja, grąžina ir tikrina viešojo transporto bilietus, ir vietinė Kotlin Android programėlė, kuria per MetaMask mobile naudojasi keleiviai, kontrolieriai ir operatorius.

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
3. Grąžinti bilietą gali tik savininkas, tik prieš aktyvavimą ir tik per `refundWindow` sekundžių nuo pirkimo.
4. Bilieto pinigai lieka grąžintini iki tol, kol bilietas aktyvuojamas, grąžinamas arba užskaitomas. Operatoriaus pajamomis jie tampa tik aktyvavus arba užskaičius bilietą.
5. Operatorius gali išsiimti ne daugiau nei `earnedWei`. Grąžintinų pinigų išsiimti niekada negalima.
6. Kontrolierius gali nubausti keleivį tik tada, kai `validUntil[passenger]` jau praėjo.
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

    Note over O,C: Paruošimas (diegimo skriptas)
    O->>C: addTicketType("Single 90 min", price, 5400)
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

1. Diegimo skriptas atlieka operatoriaus paruošimo vaidmenį: bilietų tipai, kontrolierius ir baudos dydis egzistuoja dar prieš atidarant programėlę.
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
