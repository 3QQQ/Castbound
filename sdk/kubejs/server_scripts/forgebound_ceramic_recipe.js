// Optional KubeJS recipe bridge. Requires the SDK fired ceramic data pack.
ServerEvents.recipes(event => {
  event.custom({
    type: 'forgebound:part_building',
    pattern: 'shovel',
    material: { item: 'minecraft:white_terracotta' },
    input_units: 2,
    result: {
      id: 'forgebound:data_head',
      components: {
        'forgebound:part_definition': 'forgebound_sdk_data:ceramic_shovel_head'
      }
    }
  }).id('kubejs:forgebound_white_ceramic_head')
})
