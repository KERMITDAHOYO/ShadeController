# Solar Shade Controller wiring evidence

**Status: terminal trace pending.** This drawing records the signal connections supported by the supplied relay-bench sketch and the sensor connections described in the project prompt. Dashed paths represent unresolved interfaces. Use the trace below to record the installed terminals and rails before commissioning motor outputs or Auto.

[Open the standalone wiring diagram](LIVE_WIRING.svg).

## Nano signal pinout

Use the labels printed on the Arduino Nano ESP32. GPIO numbers come from the Nano pinout and installed board variant. A GPIO number and the corresponding Arduino board label can have different integer values in the IDE. [Arduino Nano ESP32 full pinout](https://docs.arduino.cc/resources/pinouts/ABX00083-full-pinout.pdf)

| Nano label | ESP32-S3 | Connection or role | Evidence |
| --- | --- | --- | --- |
| D3 | GPIO6 | Upper limit NC. Switch COM returns to Nano GND. Resting closed = LOW. Asserted or open wire = HIGH. | Attached sketch confirms assignment. Physical terminals and overtravel path pending. |
| D4 | GPIO7 | Lower limit NC. Switch COM returns to Nano GND. Resting closed = LOW. Asserted or open wire = HIGH. | Attached sketch confirms assignment. Physical terminals and overtravel path pending. |
| D5 | GPIO8 | Retract command to relay interface IN1. Active HIGH, inactive LOW at the Nano side. | Attached sketch confirms assignment. Supply, interface threshold, inactive bias and physical release pending. |
| D6 | GPIO9 | Deploy command to relay interface IN2. Active HIGH, inactive LOW at the Nano side. | Attached sketch confirms assignment. Supply, interface threshold, inactive bias and physical release pending. |
| D7 | GPIO10 | Requested DS18B20 DQ. Tentative external 3.3 V supply with DQ pull-up to 3V3 and common ground. | Earlier wiring reported in prompt. Attached sketch instead has optional, disabled MAX31865 support. Verify actual probe, terminals and resistor. |
| A0 | GPIO1 | Junction of one 10 kΩ leg to brown, one to 3V3 and one to GND. Sensor blue returns to GND. | Project prompt. Actual sensor model, signal polarity, bias and voltage response pending. |
| 3V3 | — | Requested A0 bias rail and tentative DS18B20 VDD and DQ pull-up rail. | Physical rail and probe supply pending. |
| GND | — | Switch COMs, 10 kΩ A0 bias return, wind sensor blue and provisional probe ground. | Signal returns as above. Relay supply/ground reference and chassis bonds pending. |
| USB-C / VIN | — | Nano power input. | Installed input, regulator, rail, ground and orientation pending. |
| All other header pins | — | No assignments made by this firmware. | Record any installed conductors during trace. |

Analog Devices specifies a 4.7 kΩ pull-up for the externally powered DS18B20 reference wiring. The installed value, probe lead colors and supply remain to be confirmed. [DS18B20 data sheet](https://www.analog.com/media/en/technical-documentation/data-sheets/ds18b20.pdf)

## Signal and power map

```mermaid
flowchart LR
    subgraph LV["LOW VOLTAGE · controller signals"]
        direction LR
        APP["Android app"] <-->|"Local Wi-Fi"| N["Nano ESP32"]
        N ---|"D3 · INPUT_PULLUP"| U["Upper switch NC"]
        N ---|"D4 · INPUT_PULLUP"| L["Lower switch NC"]
        U ---|"COM"| G["Nano GND"]
        L ---|"COM"| G
        N -->|"D5 · HIGH"| IN1["Relay retract · IN1"]
        N -->|"D6 · HIGH"| IN2["Relay deploy · IN2"]
        N -.-|"D7 · DQ"| T["DS18B20 · pinout pending"]
        V["3V3"] -.-|"4.7 kΩ reference pull-up"| T
        V -.-|"VDD"| T
        T -.-|"GND"| G
        N -.-|"A0"| J["A0 junction"]
        V -.-|"10 kΩ"| J
        J -.-|"10 kΩ"| G
        J -.-|"10 kΩ"| W["Cup sensor · brown"]
        W -.-|"blue return"| G
        R["Regulator / USB-C or VIN · TBD"] -.- N
        PS["Relay VCC / GND · TBD"] -.- IN1
        PS -.- IN2
    end
    subgraph CONTACT["RELAY CONTACTS · terminal trace pending"]
        C1["Retract COM / NO / NC"]
        C2["Deploy COM / NO / NC"]
        H["Receiver / handset command terminals"]
        C1 -.- H
        C2 -.- H
        REM["Factory remote · installed path TBD"] -.- H
    end
    subgraph HV["WINCH POWER · installed path pending"]
        BAT["Supply + / − · voltage and polarity TBD"]
        P["Fuse or breaker / cutoff · rating and order TBD"]
        RX["Factory receiver · power terminals TBD"]
        M["Winch · motor terminals and direction TBD"]
        BAT -.- P
        P -.- RX
        BAT -.-|"Return TBD"| RX
        RX -.- M
    end
    IN1 -.-|"Relay module channel association to verify"| C1
    IN2 -.-|"Relay module channel association to verify"| C2
    H -.- RX
    classDef power fill:#fff0db,stroke:#ad5318,color:#392310
    classDef signal fill:#e0f3f5,stroke:#1c6772,color:#123139
    class BAT,P,RX,M power
    class N,G,V,APP,U,L,IN1,IN2,T,J,W,R,PS signal
```

The power grouping follows the factory receiver architecture shown in Figure E for item 56258. The installed rail, protective device and receiver socket pinout cannot be inferred from that figure. [BADLAND 56258 owner’s manual](https://manuals.harborfreight.com/manuals/56000-56999/56258-193175554178.pdf#page=10)

## De-energized evidence needed

| Trace item | Record from prototype |
| --- | --- |
| Supply and interruption | Label, measured nominal rail, positive/return conductors, fuse or breaker type/rating, cutoff label and the path each actually interrupts. |
| Receiver and motor | Receiver model, battery input terminals, both motor leads, winch model and observed direction for each verified command. |
| Nano supply | Source rail, regulator model, terminal polarity and measured voltage. Record whether USB-C or VIN is used. |
| Relay supply and input interface | Module marking, VCC/JD-VCC jumper if present, ground/reference, logic thresholds and power-up inactive bias. Confirm IN1 and IN2 assignment and physical drop-out with load isolated. |
| Retract relay contacts | Mark the actual conductor for COM, NO and NC individually, including unused terminals. Record its mate at the receiver or handset. |
| Deploy relay contacts | Mark the actual conductor for COM, NO and NC individually, including unused terminals. Record its mate at the receiver or handset. |
| Plug orientation | Photo of mating face, key/latch orientation, pin labels and terminal mapping. |
| Sensors and limits | Probe part number and pull-up, ADC resistor junction, switch COM/NC terminals and observed input at each end. Record wind voltage and validity before and after disconnecting the sensor cable. |
| Remote handoff | Retained receiver/handset options and whether they bypass Nano control. Confirm what app Stop, hardware cutoff and the limit paths stop independently. After motion outside Nano tracking, use Re-home before trusting position. |

If the installed 3V3 and GND bias legs are equal and brown is open, the ideal divider is roughly 1.65 V. This calculated value is a test hypothesis. Measure the actual circuit and distinguish an electrical sample from a verified wind signal, especially if the open-cable output overlaps normal readings.

During powered testing follow the exact installed winch instructions, with the rig in view. For manual 56258, the stated maximum-load example is 45 seconds winching followed by at least 14 minutes 15 seconds rest. Account for consecutive full calibration strokes and actual load. [Duty cycle, page 14](https://manuals.harborfreight.com/manuals/56000-56999/56258-193175554178.pdf#page=14)

