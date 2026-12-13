// A small dogma pack in the shape ESI returns (types with category_id, dogma/effects, dogma/attributes), for the
// fitting engine's tests. SYNTHETIC: attribute and effect ids are EVE's where the engine names them (mass 4, maxVelocity
// 37, the resonances, slot effects 11-13…); the bonus attributes (9000s), effects (9100s) and every value are made up
// to give round numbers. It is not CCP data and proves the rules, not EVE's exact figures.
export const attr = (id, name, {def = 0, stackable = true, high = true} = {}) => ({attribute_id:id, name, default_value:def, stackable, high_is_good:high});
export const type = (id, name, group, category, attrs = {}, effects = [], extra = {}) => ({type_id:id, name, group_id:group, category_id:category, published:true,
  dogma_attributes:Object.entries(attrs).map(([a, v]) => ({attribute_id:Number(a), value:v})), dogma_effects:effects.map(e => typeof e === 'number' ? {effect_id:e, is_default:false} : e), ...extra});
export const effect = (id, name, category, modifiers = [], extra = {}) => ({effect_id:id, name, effect_category:category, modifiers, ...extra});
export const mod = (func, domain, modified, modifying, operator, extra = {}) => ({func, domain, modified_attribute_id:modified, modifying_attribute_id:modifying, operator, ...extra});

export const A = {mass:4, hp:9, power:30, powerOutput:11, cpu:50, cpuOutput:48, speedFactor:20, maxVelocity:37, rof:51, rechargeRate:55, cpuNeed:50,
  capNeed:6, damageMultiplier:64, shieldBonus:68, agility:70, duration:73, maxTargetRange:76, armorDamage:84, hullDamage:83, launcherSlots:101, turretSlots:102,
  hullExp:111, hullKin:109, hullTherm:110, hullEm:113, em:114, exp:116, kin:117, therm:118, lowSlots:12, medSlots:13, hiSlots:14,
  req1:182, req2:183, maxLocked:192, radar:208, ladar:209, magnet:210, grav:211, missileMult:212, shield:263, armor:265,
  armorEm:267, armorExp:268, armorKin:269, armorTherm:270, shieldEm:271, shieldExp:272, shieldKin:273, shieldTherm:274,
  req1Level:277, req2Level:278, skillLevel:280, droneCapacity:283, maxDrones:352, rechargeShield:479, capacity482:482, sig:552,
  scanRes:564, boostFactor:567, massAddition:796, sigBonus:554, rigSlots:1137, calibration:1132, calibrationCost:1153,
  bandwidth:1271, bandwidthUsed:1272, volume:161, chargeSize:128, chargeGroup1:604,
  // made up
  skillRofBonus:9001, skillDmgBonus:9002, hullDmgBonus:9003, roleDmgBonus:9004, eliteRofBonus:9005, plateHp:9006, ammoRange:9007,
  modDmgMult:9008, hardener:9009, implantBonus:9010, droneDmgBonus:9011, groupBonus:9012, selfBonus:9013, overloadRof:9014};

const resonance = (id, name) => attr(id, name, {def:1, stackable:false, high:false});
export const ATTRIBUTES = [
  attr(A.mass, 'mass'), attr(A.hp, 'hp'), attr(A.power, 'power'), attr(A.powerOutput, 'powerOutput'), attr(A.cpu, 'cpu'), attr(A.cpuOutput, 'cpuOutput'),
  attr(A.speedFactor, 'speedFactor'), attr(A.maxVelocity, 'maxVelocity', {stackable:false}), attr(A.rof, 'speed', {stackable:false, high:false}),
  attr(A.rechargeRate, 'rechargeRate', {high:false}), attr(A.capNeed, 'capacitorNeed', {high:false}), attr(A.damageMultiplier, 'damageMultiplier', {def:1, stackable:false}),
  attr(A.shieldBonus, 'shieldBonus'), attr(A.agility, 'agility', {stackable:false, high:false}), attr(A.duration, 'duration', {high:false}),
  attr(A.maxTargetRange, 'maxTargetRange', {stackable:false}), attr(A.armorDamage, 'armorDamageAmount'), attr(A.hullDamage, 'structureDamageAmount'),
  attr(A.launcherSlots, 'launcherSlotsLeft'), attr(A.turretSlots, 'turretSlotsLeft'),
  resonance(A.hullEm, 'emDamageResonance'), resonance(A.hullExp, 'explosiveDamageResonance'), resonance(A.hullKin, 'kineticDamageResonance'), resonance(A.hullTherm, 'thermalDamageResonance'),
  attr(A.em, 'emDamage'), attr(A.exp, 'explosiveDamage'), attr(A.kin, 'kineticDamage'), attr(A.therm, 'thermalDamage'),
  attr(A.lowSlots, 'lowSlots'), attr(A.medSlots, 'medSlots'), attr(A.hiSlots, 'hiSlots'), attr(A.req1, 'requiredSkill1'), attr(A.req2, 'requiredSkill2'),
  attr(A.maxLocked, 'maxLockedTargets'), attr(A.radar, 'scanRadarStrength'), attr(A.ladar, 'scanLadarStrength'), attr(A.magnet, 'scanMagnetometricStrength'),
  attr(A.grav, 'scanGravimetricStrength'), attr(A.missileMult, 'missileDamageMultiplier', {def:1}), attr(A.shield, 'shieldCapacity'), attr(A.armor, 'armorHP'),
  resonance(A.armorEm, 'armorEmDamageResonance'), resonance(A.armorExp, 'armorExplosiveDamageResonance'), resonance(A.armorKin, 'armorKineticDamageResonance'),
  resonance(A.armorTherm, 'armorThermalDamageResonance'), resonance(A.shieldEm, 'shieldEmDamageResonance'), resonance(A.shieldExp, 'shieldExplosiveDamageResonance'),
  resonance(A.shieldKin, 'shieldKineticDamageResonance'), resonance(A.shieldTherm, 'shieldThermalDamageResonance'),
  attr(A.req1Level, 'requiredSkill1Level'), attr(A.req2Level, 'requiredSkill2Level'), attr(A.skillLevel, 'skillLevel'), attr(A.droneCapacity, 'droneCapacity'),
  attr(A.maxDrones, 'maxActiveDrones'), attr(A.rechargeShield, 'shieldRechargeRate', {high:false}), attr(A.capacity482, 'capacitorCapacity'),
  attr(A.sig, 'signatureRadius', {stackable:false, high:false}), attr(A.scanRes, 'scanResolution', {stackable:false}), attr(A.boostFactor, 'speedBoostFactor'),
  attr(A.massAddition, 'massAddition'), attr(A.sigBonus, 'signatureRadiusBonus'), attr(A.rigSlots, 'rigSlots'), attr(A.calibration, 'upgradeCapacity'),
  attr(A.calibrationCost, 'upgradeCost'), attr(A.bandwidth, 'droneBandwidth'), attr(A.bandwidthUsed, 'droneBandwidthUsed'), attr(A.volume, 'volume'),
  attr(A.chargeSize, 'chargeSize'), attr(A.chargeGroup1, 'chargeGroup1'),
  attr(A.skillRofBonus, 'turretSpeeBonus'), attr(A.skillDmgBonus, 'damageMultiplierBonus'), attr(A.hullDmgBonus, 'shipBonusMF'),
  attr(A.roleDmgBonus, 'shipBonusRole7'), attr(A.eliteRofBonus, 'eliteBonusGunship1'), attr(A.plateHp, 'armorHPBonusAdd'), attr(A.ammoRange, 'weaponRangeMultiplier', {def:1}),
  attr(A.modDmgMult, 'damageMultiplierModule'), attr(A.hardener, 'resistanceBonus'), attr(A.implantBonus, 'implantBonusVelocity'), attr(A.droneDmgBonus, 'droneDamageBonus'),
  attr(A.groupBonus, 'groupBonus'), attr(A.selfBonus, 'selfScaledBonus'), attr(A.overloadRof, 'overloadRofBonus'),
];

export const E = {loPower:11, hiPower:12, medPower:13, online:16, rigSlot:2663, turretFitted:42, launcherFitted:40, mwd:6730, ab:6731,
  gunnery:9101, surgical:9102, hullDmg:9103, roleDmg:9104, eliteRof:9105, plate:9106, ammo:9107, dmgMod:9108, hardener:9109, implant:9110, drones:9111,
  droneDmg:9112, group:9113, selfScale:9114, selfScaleUse:9115, targetPaint:9116, turretUse:9117, overheat:9118};
const SHIP = 'shipID', CHAR = 'charID', ITEM = 'itemID', OTHER = 'otherID';
export const EFFECTS = [
  effect(E.loPower, 'loPower', 0), effect(E.hiPower, 'hiPower', 0), effect(E.medPower, 'medPower', 0), effect(E.rigSlot, 'rigSlot', 0), effect(E.online, 'online', 4),
  effect(E.turretFitted, 'turretFitted', 0), effect(E.launcherFitted, 'launcherFitted', 0),
  // A turret's cycle: costs capacitor, the cycle time is its rate of fire.
  effect(E.turretUse, 'projectileFired', 1, [], {duration_attribute_id:A.rof, discharge_attribute_id:A.capNeed}),
  // Gunnery: -2% rate of fire per level on turrets that need it.
  effect(E.gunnery, 'turretSpeeBonusPostPercentSpeedLocationShipModulesRequiringGunnery', 0, [mod('LocationRequiredSkillModifier', SHIP, A.rof, A.skillRofBonus, 6, {skill_id:-1})]),
  // A damage skill: +3% per level, owner-wide.
  effect(E.surgical, 'surgicalStrikeDamageMultiplierBonusPostPercentDamageMultiplierLocationShipModulesRequiringGunnery', 0, [mod('LocationRequiredSkillModifier', SHIP, A.damageMultiplier, A.skillDmgBonus, 6, {skill_id:3300})]),
  effect(E.hullDmg, 'shipProjectileDmgMF', 0, [mod('LocationRequiredSkillModifier', SHIP, A.damageMultiplier, A.hullDmgBonus, 6, {skill_id:3300})]),
  effect(E.roleDmg, 'shipRoleDamage', 0, [mod('LocationRequiredSkillModifier', SHIP, A.damageMultiplier, A.roleDmgBonus, 6, {skill_id:3300})]),
  effect(E.eliteRof, 'eliteBonusGunshipRof', 0, [mod('LocationRequiredSkillModifier', SHIP, A.rof, A.eliteRofBonus, 6, {skill_id:3300})]),
  effect(E.plate, 'armorHPBonusAdd', 0, [mod('ItemModifier', SHIP, A.armor, A.plateHp, 2), mod('ItemModifier', SHIP, A.mass, A.massAddition, 2)]),
  effect(E.ammo, 'ammoInfluenceRange', 0, [mod('ItemModifier', OTHER, A.maxTargetRange, A.ammoRange, 4)]),
  effect(E.dmgMod, 'damageMultiplierBonusPassive', 0, [mod('LocationGroupModifier', SHIP, A.damageMultiplier, A.modDmgMult, 4, {group_id:55})]),
  effect(E.hardener, 'modifyActiveArmorResonancePostPercent', 1, [mod('ItemModifier', SHIP, A.armorEm, A.hardener, 6), mod('ItemModifier', SHIP, A.armorTherm, A.hardener, 6)], {duration_attribute_id:A.duration, discharge_attribute_id:A.capNeed}),
  effect(E.implant, 'implantVelocityBonus', 0, [mod('ItemModifier', SHIP, A.maxVelocity, A.implantBonus, 6)]),
  effect(E.drones, 'dronesSkillBoostMaxActiveDroneBonus', 0, [mod('ItemModifier', CHAR, A.maxDrones, A.skillLevel, 2)]),
  effect(E.droneDmg, 'droneDmgBonus', 0, [mod('OwnerRequiredSkillModifier', CHAR, A.damageMultiplier, A.droneDmgBonus, 6, {skill_id:3436})]),
  effect(E.group, 'groupSpeed', 0, [mod('LocationGroupModifier', SHIP, A.rof, A.groupBonus, 6, {group_id:55})]),
  // A skill whose data multiplies its bonus by its level itself, then applies the result.
  effect(E.selfScale, 'selfScaleLevel', 0, [mod('ItemModifier', ITEM, A.selfBonus, A.skillLevel, 4)]),
  effect(E.selfScaleUse, 'selfScaleUse', 0, [mod('ItemModifier', SHIP, A.shield, A.selfBonus, 6)]),
  effect(E.targetPaint, 'targetPaint', 2, [mod('ItemModifier', 'targetID', A.sig, A.sigBonus, 6)]),
  effect(E.overheat, 'overloadSelfDurationBonus', 5, [mod('ItemModifier', ITEM, A.rof, A.overloadRof, 6)]),
  effect(E.ab, 'moduleBonusAfterburner', 1, [mod('ItemModifier', SHIP, A.mass, A.massAddition, 2)], {duration_attribute_id:A.duration, discharge_attribute_id:A.capNeed}),
  effect(E.mwd, 'moduleBonusMicrowarpdrive', 1, [mod('ItemModifier', SHIP, A.mass, A.massAddition, 2), mod('ItemModifier', SHIP, A.sig, A.sigBonus, 6)], {duration_attribute_id:A.duration, discharge_attribute_id:A.capNeed}),
];

export const T = {rifter:587, gunnery:3300, surgical:3315, frigate:3329, assault:12095, drones:3436, droneSkill:3437, selfSkill:3999,
  autocannon:484, gyro:519, plate:11293, hardener:11269, ab:12052, mwd:5973, ammo:185, implant:13219, drone:2486, character:1373};
export const TYPES = [
  type(T.character, 'Character', 1, 3, {[A.maxDrones]:0, [A.missileMult]:1, [A.maxLocked]:2}),
  type(T.gunnery, 'Gunnery', 255, 16, {[A.skillRofBonus]:-2}, [E.gunnery]),
  type(T.surgical, 'Surgical Strike', 255, 16, {[A.skillDmgBonus]:3}, [E.surgical]),
  type(T.frigate, 'Minmatar Frigate', 257, 16, {}, []),
  type(T.assault, 'Assault Frigates', 257, 16, {}, []),
  type(T.drones, 'Drones', 273, 16, {}, [E.drones]),
  type(T.droneSkill, 'Drone Interfacing', 273, 16, {[A.droneDmgBonus]:10, [A.req1]:T.drones}, [E.droneDmg]),
  type(T.selfSkill, 'Shield Upgrades (self-scaled)', 1209, 16, {[A.selfBonus]:5}, [E.selfScale, E.selfScaleUse]),
  type(T.rifter, 'Rifter', 25, 6, {[A.hp]:350, [A.armor]:400, [A.shield]:450, [A.capacity482]:250, [A.rechargeRate]:125000, [A.maxVelocity]:350,
    [A.agility]:3.2, [A.sig]:35, [A.maxTargetRange]:22500, [A.scanRes]:660, [A.maxLocked]:4, [A.ladar]:8, [A.rechargeShield]:625000,
    [A.cpuOutput]:130, [A.powerOutput]:41, [A.hiSlots]:4, [A.medSlots]:3, [A.lowSlots]:3, [A.rigSlots]:3, [A.calibration]:400, [A.turretSlots]:3, [A.launcherSlots]:2,
    [A.armorEm]:0.4, [A.armorExp]:0.9, [A.armorKin]:0.75, [A.armorTherm]:0.65, [A.shieldEm]:1, [A.shieldExp]:0.5, [A.shieldKin]:0.6, [A.shieldTherm]:0.8,
    [A.hullEm]:0.67, [A.hullExp]:0.67, [A.hullKin]:0.67, [A.hullTherm]:0.67, [A.hullDmgBonus]:5, [A.roleDmgBonus]:10, [A.eliteRofBonus]:-5,
    [A.req1]:T.frigate, [A.req2]:T.assault, [A.droneCapacity]:5, [A.bandwidth]:5}, [E.hullDmg, E.roleDmg, E.eliteRof], {mass:1000000}),
  type(T.autocannon, '150mm Light AutoCannon I', 55, 7, {[A.rof]:2500, [A.damageMultiplier]:2, [A.cpu]:9, [A.power]:4, [A.capNeed]:0, [A.req1]:T.gunnery, [A.req1Level]:1, [A.maxTargetRange]:1200, [A.overloadRof]:-15,
    [A.chargeGroup1]:83, [A.chargeSize]:1},
    [E.hiPower, E.turretFitted, E.online, {effect_id:E.turretUse, is_default:true}, E.overheat]),
  type(T.gyro, 'Gyrostabilizer I', 59, 7, {[A.modDmgMult]:1.1, [A.cpu]:20, [A.power]:1}, [E.loPower, E.online, E.dmgMod]),
  type(T.plate, '200mm Steel Plates I', 329, 7, {[A.plateHp]:400, [A.massAddition]:500000, [A.cpu]:12, [A.power]:20}, [E.loPower, E.online, E.plate]),
  type(T.hardener, 'Armor EM Hardener I', 328, 7, {[A.hardener]:-50, [A.duration]:10000, [A.capNeed]:20, [A.cpu]:30, [A.power]:1}, [E.loPower, E.online, {effect_id:E.hardener, is_default:true}]),
  type(T.ab, '1MN Afterburner I', 46, 7, {[A.speedFactor]:112.5, [A.boostFactor]:1500000, [A.massAddition]:500000, [A.duration]:10000, [A.capNeed]:4.5, [A.cpu]:15, [A.power]:10},
    [E.medPower, E.online, {effect_id:E.ab, is_default:true}]),
  type(T.mwd, '5MN Microwarpdrive I', 46, 7, {[A.speedFactor]:500, [A.boostFactor]:1500000, [A.massAddition]:500000, [A.sigBonus]:500, [A.duration]:10000, [A.capNeed]:22, [A.cpu]:25, [A.power]:18},
    [E.medPower, E.online, {effect_id:E.mwd, is_default:true}]),
  type(T.ammo, 'EMP S', 83, 8, {[A.em]:9, [A.exp]:2, [A.kin]:2, [A.ammoRange]:0.5, [A.volume]:0.0025, [A.chargeSize]:1}, [E.ammo]),
  type(T.implant, 'Zor\'s Custom Navigation Hyper-Link', 300, 20, {[A.implantBonus]:5}, [E.implant]),
  type(T.drone, 'Warrior I', 100, 18, {[A.damageMultiplier]:1, [A.exp]:12, [A.rof]:4000, [A.req1]:T.drones, [A.volume]:5, [A.bandwidthUsed]:5}, []),
];

export const RAW = {types:Object.fromEntries(TYPES.map(t => [t.type_id, t])), effects:Object.fromEntries(EFFECTS.map(e => [e.effect_id, e])),
  attributes:Object.fromEntries(ATTRIBUTES.map(a => [a.attribute_id, a]))};

/** RAW plus a test's own attributes, effects and types (arrays of the objects above); RAW itself stays as it is. */
export const extend = ({attributes = [], effects = [], types = []} = {}) => {
  const byId = (list, key) => Object.fromEntries(list.map(x => [x[key], x]));
  return {attributes:{...RAW.attributes, ...byId(attributes, 'attribute_id')}, effects:{...RAW.effects, ...byId(effects, 'effect_id')}, types:{...RAW.types, ...byId(types, 'type_id')}};
};
