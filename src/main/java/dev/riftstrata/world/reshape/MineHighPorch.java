package dev.riftstrata.world.reshape;

import java.util.*;
import java.util.function.Function;
import java.util.function.LongConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.block.state.properties.RailShape;

/** Exact versioned H5 source and typed-role authority. Derived from both
 * identical full role rosters of R67 port25_v3; no world read or write. */
final class MineHighPorch {
    private MineHighPorch(){}
    private static BlockPos at(int code){return new BlockPos(code>>10,(code>>5)&31,code&31);}
    private static List<BlockPos> positions(int... codes){var out=new ArrayList<BlockPos>();for(int code:codes)out.add(at(code));return List.copyOf(out);}
    private static void put(Map<BlockPos,BlockState> m,BlockState state,int... codes){for(int code:codes)if(m.put(at(code),state)!=null)throw new IllegalStateException("duplicate H5 role");}
    private static Map<BlockPos,BlockState> source(){
        var m=new HashMap<BlockPos,BlockState>();
        put(m,Blocks.AIR.defaultBlockState(),1075, 1107, 1139, 1235, 1267, 1299, 1332, 1333, 2098, 2130, 2162, 2194, 2226, 2228, 2229, 2230, 2258, 2260, 2261, 2262, 2290, 2292, 2293, 2294, 2323, 2356, 2357, 3120, 3122, 3152, 3153, 3154, 3184, 3185, 3186, 3215, 3216, 3217, 3218, 3248, 3249, 3250, 3252, 3253, 3254, 3281, 3282, 3284, 3285, 3286, 3314, 3316, 3317, 3318, 3347, 3380, 3381, 4143, 4145, 4146, 4175, 4178, 4207, 4238, 4271, 4276, 4277, 4278, 4304, 4308, 4309, 4310, 4337, 4340, 4341, 4342, 4370, 4403, 4404, 4405, 5166, 5167, 5198, 5199, 5200, 5230, 5231, 5232, 5233, 5262, 5264, 5265, 5266, 5295, 5297, 5298, 5299, 5300, 5301, 5328, 5330, 5331, 5332, 5333, 5361, 5363, 5364, 5365, 5394, 5427, 5428, 5429, 6190, 6191, 6222, 6223, 6224, 6254, 6255, 6256, 6257, 6286, 6288, 6289, 6290, 6319, 6321, 6322, 6323, 6324, 6325, 6352, 6354, 6355, 6356, 6357, 6385, 6387, 6388, 6389, 6418, 6451, 6452, 6453, 7215, 7217, 7218, 7219, 7247, 7250, 7279, 7310, 7343, 7376, 7409, 7442, 7475, 7476, 7477, 8244, 8245, 8271, 8272, 8273, 8276, 8277, 8303, 8304, 8305, 8306, 8308, 8309, 8335, 8336, 8337, 8338, 8339, 8340, 8341, 8368, 8369, 8370, 8371, 8372, 8373, 8401, 8402, 8403, 8404, 8405, 8434, 8435, 8436, 8437, 8467, 8468, 8469);
        put(m,Blocks.DEEPSLATE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING,Direction.SOUTH).setValue(StairBlock.HALF,Half.BOTTOM).setValue(StairBlock.SHAPE,StairsShape.STRAIGHT).setValue(BlockStateProperties.WATERLOGGED,false),5168, 5201, 5234, 5267, 6192, 6225, 6258, 6291);
        put(m,Blocks.DEEPSLATE_BRICKS.defaultBlockState(),1044, 1045, 1076, 1077, 1108, 1109, 1140, 1141, 1172, 1173, 1204, 1205, 1206, 1236, 1237, 1238, 1268, 1269, 1270, 1300, 1301, 1302, 2067, 2068, 2069, 2070, 2099, 2100, 2101, 2102, 2131, 2132, 2133, 2134, 2163, 2164, 2165, 2166, 2195, 2196, 2197, 2198, 2227, 2259, 2291, 2324, 2325, 2326, 3091, 3092, 3093, 3094, 3123, 3124, 3125, 3126, 3155, 3156, 3157, 3158, 3187, 3188, 3189, 3190, 3219, 3220, 3221, 3222, 3251, 3283, 3315, 3348, 3349, 3350, 4115, 4116, 4117, 4118, 4144, 4147, 4148, 4149, 4150, 4176, 4177, 4179, 4180, 4181, 4182, 4208, 4209, 4210, 4211, 4212, 4213, 4214, 4239, 4240, 4241, 4242, 4243, 4244, 4245, 4246, 4272, 4273, 4274, 4275, 4305, 4306, 4307, 4338, 4339, 4371, 4372, 4373, 4374, 5136, 5137, 5138, 5139, 5140, 5141, 5169, 5170, 5171, 5172, 5173, 5202, 5203, 5204, 5205, 5235, 5236, 5237, 5263, 5268, 5269, 5296, 5302, 5329, 5334, 5362, 5366, 5395, 5396, 5397, 5398, 6165, 6193, 6194, 6195, 6196, 6197, 6226, 6227, 6228, 6229, 6259, 6260, 6261, 6287, 6292, 6293, 6320, 6326, 6353, 6358, 6386, 6390, 6419, 6420, 6421, 7189, 7216, 7220, 7221, 7248, 7249, 7252, 7253, 7280, 7281, 7282, 7284, 7285, 7311, 7312, 7313, 7314, 7315, 7316, 7317, 7344, 7345, 7346, 7347, 7348, 7349, 7377, 7378, 7379, 7380, 7381, 7410, 7411, 7412, 7413, 7443, 7444, 7445);
        put(m,Blocks.POLISHED_DEEPSLATE.defaultBlockState(),6160, 6161, 6162, 6163, 6164, 7188);
        put(m,Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE,RailShape.NORTH_SOUTH).setValue(BlockStateProperties.WATERLOGGED,false),8239);
        if(m.size()!=423)throw new IllegalStateException("H5 source roster");
        return Map.copyOf(m);
    }
    private static Map<BlockPos,BlockState> typed(){
        var m=new HashMap<BlockPos,BlockState>();
        put(m,Blocks.AIR.defaultBlockState(),2231, 2232, 2263, 2264, 2295, 2296, 3255, 3256, 3287, 3288, 3319, 3320, 4279, 4280, 4311, 4312, 4343, 4344);
        put(m,Blocks.DEEPSLATE_BRICKS.defaultBlockState(),1207, 1208, 1239, 1240, 1271, 1272, 2327, 2328, 3351, 3352, 4375, 4376, 5303, 5304, 5335, 5336, 5367, 5368);
        put(m,Blocks.DEEPSLATE_TILES.defaultBlockState(),2199, 2200, 3223, 3224, 4247, 4248);
        if(m.size()!=42)throw new IllegalStateException("H5 typed roster");
        return Map.copyOf(m);
    }
    private static final Map<BlockPos,BlockState> SOURCE=source(),TYPED=typed();
    private static final List<BlockPos> SOURCE_ROWS=positions(1044, 1045, 1075, 1076, 1077, 1107, 1108, 1109, 1139, 1140, 1141, 1172, 1173, 1204, 1205, 1206, 1235, 1236, 1237, 1238, 1267, 1268, 1269, 1270, 1299, 1300, 1301, 1302, 1332, 1333, 2067, 2068, 2069, 2070, 2098, 2099, 2100, 2101, 2102, 2130, 2131, 2132, 2133, 2134, 2162, 2163, 2164, 2165, 2166, 2194, 2195, 2196, 2197, 2198, 2226, 2227, 2228, 2229, 2230, 2258, 2259, 2260, 2261, 2262, 2290, 2291, 2292, 2293, 2294, 2323, 2324, 2325, 2326, 2356, 2357, 3091, 3092, 3093, 3094, 3120, 3122, 3123, 3124, 3125, 3126, 3152, 3153, 3154, 3155, 3156, 3157, 3158, 3184, 3185, 3186, 3187, 3188, 3189, 3190, 3215, 3216, 3217, 3218, 3219, 3220, 3221, 3222, 3248, 3249, 3250, 3251, 3252, 3253, 3254, 3281, 3282, 3283, 3284, 3285, 3286, 3314, 3315, 3316, 3317, 3318, 3347, 3348, 3349, 3350, 3380, 3381, 4115, 4116, 4117, 4118, 4143, 4144, 4145, 4146, 4147, 4148, 4149, 4150, 4175, 4176, 4177, 4178, 4179, 4180, 4181, 4182, 4207, 4208, 4209, 4210, 4211, 4212, 4213, 4214, 4238, 4239, 4240, 4241, 4242, 4243, 4244, 4245, 4246, 4271, 4272, 4273, 4274, 4275, 4276, 4277, 4278, 4304, 4305, 4306, 4307, 4308, 4309, 4310, 4337, 4338, 4339, 4340, 4341, 4342, 4370, 4371, 4372, 4373, 4374, 4403, 4404, 4405, 5136, 5137, 5138, 5139, 5140, 5141, 5166, 5167, 5168, 5169, 5170, 5171, 5172, 5173, 5198, 5199, 5200, 5201, 5202, 5203, 5204, 5205, 5230, 5231, 5232, 5233, 5234, 5235, 5236, 5237, 5262, 5263, 5264, 5265, 5266, 5267, 5268, 5269, 5295, 5296, 5297, 5298, 5299, 5300, 5301, 5302, 5328, 5329, 5330, 5331, 5332, 5333, 5334, 5361, 5362, 5363, 5364, 5365, 5366, 5394, 5395, 5396, 5397, 5398, 5427, 5428, 5429, 6160, 6161, 6162, 6163, 6164, 6165, 6190, 6191, 6192, 6193, 6194, 6195, 6196, 6197, 6222, 6223, 6224, 6225, 6226, 6227, 6228, 6229, 6254, 6255, 6256, 6257, 6258, 6259, 6260, 6261, 6286, 6287, 6288, 6289, 6290, 6291, 6292, 6293, 6319, 6320, 6321, 6322, 6323, 6324, 6325, 6326, 6352, 6353, 6354, 6355, 6356, 6357, 6358, 6385, 6386, 6387, 6388, 6389, 6390, 6418, 6419, 6420, 6421, 6451, 6452, 6453, 7188, 7189, 7215, 7216, 7217, 7218, 7219, 7220, 7221, 7247, 7248, 7249, 7250, 7252, 7253, 7279, 7280, 7281, 7282, 7284, 7285, 7310, 7311, 7312, 7313, 7314, 7315, 7316, 7317, 7343, 7344, 7345, 7346, 7347, 7348, 7349, 7376, 7377, 7378, 7379, 7380, 7381, 7409, 7410, 7411, 7412, 7413, 7442, 7443, 7444, 7445, 7475, 7476, 7477, 8239, 8244, 8245, 8271, 8272, 8273, 8276, 8277, 8303, 8304, 8305, 8306, 8308, 8309, 8335, 8336, 8337, 8338, 8339, 8340, 8341, 8368, 8369, 8370, 8371, 8372, 8373, 8401, 8402, 8403, 8404, 8405, 8434, 8435, 8436, 8437, 8467, 8468, 8469);
    private static final List<BlockPos> ROSTER=positions(1044, 1045, 1076, 1077, 1108, 1109, 1140, 1141, 1172, 1173, 2067, 2068, 2069, 2070, 2099, 2100, 2101, 2102, 2131, 2132, 2133, 2134, 2163, 2164, 2165, 2166, 2195, 2196, 2197, 2198, 3091, 3092, 3093, 3094, 3123, 3124, 3125, 3126, 3155, 3156, 3157, 3158, 3187, 3188, 3189, 3190, 3219, 3220, 3221, 3222, 4115, 4116, 4117, 4118, 4147, 4148, 4149, 4150, 4179, 4180, 4181, 4182, 4211, 4212, 4213, 4214, 4243, 4244, 4245, 4246, 5136, 5137, 5138, 5139, 5140, 5141, 5169, 5170, 5171, 5172, 5173, 5202, 5203, 5204, 5205, 5235, 5236, 5237, 5268, 5269, 6160, 6161, 6162, 6163, 6164, 6165, 6193, 6194, 6195, 6196, 6197, 6226, 6227, 6228, 6229, 6259, 6260, 6261, 6292, 6293, 7188, 7189, 7220, 7221, 7252, 7253, 7284, 7285, 7316, 7317);
    private static final List<BlockPos> BOUNDARY=positions(1075, 1107, 1139, 1235, 1267, 1299, 1332, 1333, 2098, 2130, 2162, 2194, 2226, 2228, 2229, 2230, 2258, 2260, 2261, 2262, 2290, 2292, 2293, 2294, 2323, 2356, 2357, 3120, 3122, 3152, 3153, 3154, 3184, 3185, 3186, 3215, 3216, 3217, 3218, 3248, 3249, 3250, 3252, 3253, 3254, 3281, 3282, 3284, 3314, 3316, 3317, 3318, 3347, 3380, 3381, 4143, 4145, 4146, 4175, 4178, 4207, 4238, 4271, 4276, 4277, 4278, 4304, 4308, 4310, 4337, 4340, 4341, 4342, 4370, 4403, 4404, 4405, 5200, 5231, 5232, 5233, 5262, 5264, 5265, 5266, 5295, 5297, 5298, 5299, 5300, 5301, 5328, 5330, 5331, 5333, 5361, 5363, 5364, 5365, 5394, 5427, 5428, 5429, 6224, 6255, 6256, 6257, 6286, 6288, 6289, 6290, 6319, 6321, 6322, 6323, 6324, 6325, 6352, 6354, 6355, 6356, 6357, 6385, 6387, 6388, 6389, 6418, 6451, 6452, 6453, 7215, 7217, 7218, 7219, 7247, 7250, 7279, 7310, 7343, 7376, 7409, 7442, 7475, 7476, 7477, 8244, 8245, 8272, 8273, 8276, 8277, 8304, 8305, 8306, 8308, 8309, 8335, 8336, 8337, 8338, 8339, 8340, 8341, 8368, 8369, 8370, 8371, 8372, 8373, 8401, 8402, 8403, 8404, 8405, 8434, 8435, 8436, 8437, 8467, 8468, 8469);
    private static final List<BlockPos> COMPLETE=positions(1044, 1045, 1075, 1076, 1077, 1107, 1108, 1109, 1139, 1140, 1141, 1172, 1173, 1204, 1205, 1206, 1207, 1208, 1235, 1236, 1237, 1238, 1239, 1240, 1267, 1268, 1269, 1270, 1271, 1272, 1299, 1300, 1301, 1302, 1332, 1333, 2067, 2068, 2069, 2070, 2098, 2099, 2100, 2101, 2102, 2130, 2131, 2132, 2133, 2134, 2162, 2163, 2164, 2165, 2166, 2194, 2195, 2196, 2197, 2198, 2199, 2200, 2226, 2227, 2228, 2229, 2230, 2231, 2232, 2258, 2259, 2260, 2261, 2262, 2263, 2264, 2290, 2291, 2292, 2293, 2294, 2295, 2296, 2323, 2324, 2325, 2326, 2327, 2328, 2356, 2357, 3091, 3092, 3093, 3094, 3120, 3122, 3123, 3124, 3125, 3126, 3152, 3153, 3154, 3155, 3156, 3157, 3158, 3184, 3185, 3186, 3187, 3188, 3189, 3190, 3215, 3216, 3217, 3218, 3219, 3220, 3221, 3222, 3223, 3224, 3248, 3249, 3250, 3251, 3252, 3253, 3254, 3255, 3256, 3281, 3282, 3283, 3284, 3285, 3286, 3287, 3288, 3314, 3315, 3316, 3317, 3318, 3319, 3320, 3347, 3348, 3349, 3350, 3351, 3352, 3380, 3381, 4115, 4116, 4117, 4118, 4143, 4144, 4145, 4146, 4147, 4148, 4149, 4150, 4175, 4176, 4177, 4178, 4179, 4180, 4181, 4182, 4207, 4208, 4209, 4210, 4211, 4212, 4213, 4214, 4238, 4239, 4240, 4241, 4242, 4243, 4244, 4245, 4246, 4247, 4248, 4271, 4272, 4273, 4274, 4275, 4276, 4277, 4278, 4279, 4280, 4304, 4305, 4306, 4307, 4308, 4309, 4310, 4311, 4312, 4337, 4338, 4339, 4340, 4341, 4342, 4343, 4344, 4370, 4371, 4372, 4373, 4374, 4375, 4376, 4403, 4404, 4405, 5136, 5137, 5138, 5139, 5140, 5141, 5166, 5167, 5168, 5169, 5170, 5171, 5172, 5173, 5198, 5199, 5200, 5201, 5202, 5203, 5204, 5205, 5230, 5231, 5232, 5233, 5234, 5235, 5236, 5237, 5262, 5263, 5264, 5265, 5266, 5267, 5268, 5269, 5295, 5296, 5297, 5298, 5299, 5300, 5301, 5302, 5303, 5304, 5328, 5329, 5330, 5331, 5332, 5333, 5334, 5335, 5336, 5361, 5362, 5363, 5364, 5365, 5366, 5367, 5368, 5394, 5395, 5396, 5397, 5398, 5427, 5428, 5429, 6160, 6161, 6162, 6163, 6164, 6165, 6190, 6191, 6192, 6193, 6194, 6195, 6196, 6197, 6222, 6223, 6224, 6225, 6226, 6227, 6228, 6229, 6254, 6255, 6256, 6257, 6258, 6259, 6260, 6261, 6286, 6287, 6288, 6289, 6290, 6291, 6292, 6293, 6319, 6320, 6321, 6322, 6323, 6324, 6325, 6326, 6352, 6353, 6354, 6355, 6356, 6357, 6358, 6385, 6386, 6387, 6388, 6389, 6390, 6418, 6419, 6420, 6421, 6451, 6452, 6453, 7188, 7189, 7215, 7216, 7217, 7218, 7219, 7220, 7221, 7247, 7248, 7249, 7250, 7252, 7253, 7279, 7280, 7281, 7282, 7284, 7285, 7310, 7311, 7312, 7313, 7314, 7315, 7316, 7317, 7343, 7344, 7345, 7346, 7347, 7348, 7349, 7376, 7377, 7378, 7379, 7380, 7381, 7409, 7410, 7411, 7412, 7413, 7442, 7443, 7444, 7445, 7475, 7476, 7477, 8239, 8244, 8245, 8271, 8272, 8273, 8276, 8277, 8303, 8304, 8305, 8306, 8308, 8309, 8335, 8336, 8337, 8338, 8339, 8340, 8341, 8368, 8369, 8370, 8371, 8372, 8373, 8401, 8402, 8403, 8404, 8405, 8434, 8435, 8436, 8437, 8467, 8468, 8469);
    private static final Set<BlockPos> WET=Set.copyOf(positions(1076, 1077, 1108, 1109, 1140, 1141, 1172, 1173, 2099, 2100, 2101, 2102, 2131, 2132, 2133, 2134, 2163, 2164, 2165, 2166, 2195, 2196, 2197, 2198, 3123, 3124, 3125, 3126, 3155, 3156, 3157, 3158, 3187, 3188, 3189, 3190, 3219, 3220, 3221, 3222, 4147, 4148, 4149, 4150, 4179, 4180, 4181, 4182, 4211, 4212, 4213, 4214, 4243, 4244, 4245, 4246, 5169, 5170, 5171, 5172, 5173, 5202, 5203, 5204, 5205, 5235, 5236, 5237, 5268, 5269, 6193, 6194, 6195, 6196, 6197, 6226, 6227, 6228, 6229, 6259, 6260, 6261, 6292, 6293, 7220, 7221, 7252, 7253, 7284, 7285, 7316, 7317)),ANCHORS=Set.copyOf(positions(1044, 1045, 2067, 2068, 2069, 2070, 3091, 3092, 3093, 3094, 4115, 4116, 4117, 4118, 5136, 5137, 5138, 5139, 5140, 5141, 6160, 6161, 6162, 6163, 6164, 6165, 7188, 7189)),FLOORS=Set.copyOf(positions(2199, 2200, 3223, 3224, 4247, 4248));
    static List<BlockPos> sourceRows(){return SOURCE_ROWS;}
    static List<BlockPos> roster(){return ROSTER;}
    static List<BlockPos> boundary(){return BOUNDARY;}
    static boolean role(BlockPos p){return SOURCE.containsKey(p);}
    static boolean cell(BlockPos p){return WET.contains(p);}
    static boolean anchor(BlockPos p){return ANCHORS.contains(p);}
    static boolean supportState(BlockPos p,BlockState state){return (cell(p)||anchor(p))&&SOURCE.get(p).equals(state);}
    static boolean authored(Function<BlockPos,BlockState> source,LongConsumer charge){
        for(var p:SOURCE_ROWS){charge.accept(1);if(!SOURCE.get(p).equals(source.apply(p)))return false;}
        for(var p:ROSTER)if(cell(p)){charge.accept(1);if(!anchor(p.atY(0)))return false;for(int y=1;y<p.getY();y++){charge.accept(1);if(!cell(p.atY(y)))return false;}}
        return true;
    }
    static boolean sameClip(BlockPos p,Function<BlockPos,BlockPos> world,LongConsumer charge){
        var tile=new ChunkPos(world.apply(p));
        for(var q:COMPLETE){charge.accept(1);if(!tile.equals(new ChunkPos(world.apply(q))))return false;}
        return true;
    }
    static boolean typedAllowed(BlockPos p,BlockState state,boolean foundation,BlockState observed){
        return state.equals(TYPED.get(p))&&foundation==FLOORS.contains(p)&&
            (observed.getFluidState().isEmpty()||FLOORS.contains(p)&&MineShaftConservation.pureSourceWater(observed));
    }
    /** Port 26 has a real recessed rear wall in a separate rectangular
     * template. The original 25 roster stays immutable. Former dry AIR
     * witnesses remain mandatory dry rows, now with exact brick state. */
    private static Map<BlockPos,BlockState> returnSource(){
        var m=new HashMap<BlockPos,BlockState>(SOURCE);
        for(var p:positions(1075, 1107, 1139, 1235, 1267, 1299, 1332, 1333)){
            if(!Blocks.AIR.defaultBlockState().equals(m.put(p,Blocks.DEEPSLATE_BRICKS.defaultBlockState())))throw new IllegalStateException("return dry replacement");
        }
        put(m,Blocks.DEEPSLATE_BRICKS.defaultBlockState(),1071, 1072, 1073, 1074, 1103, 1104, 1105, 1106, 1135, 1136, 1137, 1138, 1169, 1201, 1231, 1232, 1233, 1234, 1263, 1264, 1265, 1266, 1295, 1296, 1298, 1327, 1328, 1330, 1331);
        put(m,Blocks.CHAIN.defaultBlockState().setValue(BlockStateProperties.AXIS,Direction.Axis.X).setValue(BlockStateProperties.WATERLOGGED,false),2161);
        // Flush full-cell lamps in the dry roof, never a wet-support permission.
        for(var p:RETURN_LAMPS){
            if(!Blocks.DEEPSLATE_BRICKS.defaultBlockState().equals(m.put(p,returnLamp())))throw new IllegalStateException("return roof lamp");
        }
        if(m.size()!=453)throw new IllegalStateException("return source roster");
        return Map.copyOf(m);
    }
    private static final Set<BlockPos> RETURN_LAMPS=Set.of(new BlockPos(3,8,22),new BlockPos(5,8,19));
    private static BlockState returnLamp(){return Blocks.OCHRE_FROGLIGHT.defaultBlockState().setValue(BlockStateProperties.AXIS,Direction.Axis.Y);}
    private static final Map<BlockPos,BlockState> RETURN_SOURCE=returnSource();
    private static List<BlockPos> ordered(Collection<BlockPos> rows){
        return rows.stream().sorted(Comparator.<BlockPos>comparingInt(BlockPos::getX).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ)).toList();
    }
    private static final List<BlockPos> RETURN_ROWS=ordered(RETURN_SOURCE.keySet());
    private static List<BlockPos> returnComplete(){
        var all=new HashSet<BlockPos>(RETURN_ROWS);
        for(var p:TYPED.keySet())if(!all.add(p))throw new IllegalStateException("overlapping return role");
        if(all.size()!=495||!all.containsAll(COMPLETE))throw new IllegalStateException("return clip roster");
        return ordered(all);
    }
    private static final List<BlockPos> RETURN_COMPLETE=returnComplete();
    private static Map<BlockPos,BlockState> source(int port){
        if(!MineGradeLayout.highPorchPort(port))throw new IllegalArgumentException("high porch port");
        return MineGradeLayout.splitRootPort(port)?RETURN_SOURCE:SOURCE;
    }
    private static boolean footingColumn(int port,BlockPos p){
        if(!MineGradeLayout.footingPort(port))return false;
        var a=MineGradeLayout.footingAnchor(port);
        return p.getX()==a.getX()&&p.getZ()==a.getZ()&&p.getY()>=-MineGradeLayout.footingDepth(port)&&p.getY()<=0;
    }
    private static List<BlockPos> withFooting(int port,List<BlockPos> original){
        if(!MineGradeLayout.footingPort(port))return original;
        var a=MineGradeLayout.footingAnchor(port);int depth=MineGradeLayout.footingDepth(port);
        // The original tables are already sorted. Insert the extra lower
        // rows once, preserving every original position and order.
        int at=Collections.binarySearch(original,a.atY(-depth),Comparator.<BlockPos>comparingInt(BlockPos::getX).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ));
        if(at>=0)throw new IllegalStateException("overlapping footing row");
        at=-at-1;var out=new ArrayList<BlockPos>(original.size()+depth);
        out.addAll(original.subList(0,at));
        for(int y=-depth;y<0;y++)out.add(a.atY(y));
        out.addAll(original.subList(at,original.size()));
        return List.copyOf(out);
    }
    static List<BlockPos> sourceRows(int port){source(port);return withFooting(port,MineGradeLayout.splitRootPort(port)?RETURN_ROWS:SOURCE_ROWS);}
    static List<BlockPos> roster(int port){source(port);return withFooting(port,ROSTER);}
    static List<BlockPos> boundary(int port){source(port);return BOUNDARY;}
    static boolean role(int port,BlockPos p){return source(port).containsKey(p)||footingColumn(port,p);}
    static boolean cell(int port,BlockPos p){source(port);return cell(p)||footingColumn(port,p)&&p.getY()>-MineGradeLayout.footingDepth(port);}
    static boolean anchor(int port,BlockPos p){source(port);return footingColumn(port,p)?p.getY()==-MineGradeLayout.footingDepth(port):anchor(p);}
    static boolean supportState(int port,BlockPos p,BlockState state){source(port);return footingColumn(port,p)?Blocks.DEEPSLATE_BRICKS.defaultBlockState().equals(state):supportState(p,state);}
    /** The raft retains the exact old 26 top foundation material including
     * polished-deepslate. This is source geometry only, not wet permission. */
    static boolean raftAnchorMaterial(BlockPos p,BlockState state){
        return p.getY()==0&&ANCHORS.contains(p)&&!BOUNDARY.contains(p)
            &&state!=null&&RETURN_SOURCE.get(p).equals(state)
            &&(Blocks.DEEPSLATE_BRICKS.defaultBlockState().equals(state)||Blocks.POLISHED_DEEPSLATE.defaultBlockState().equals(state))
            &&!state.hasBlockEntity()&&state.getFluidState().isEmpty()
            &&state.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,p);
    }
    static boolean authored(int port,Function<BlockPos,BlockState> actual,LongConsumer charge){
        if(port==25)return authored(actual,charge);
        var expected=source(port);
        for(var p:sourceRows(port)){
            charge.accept(1);var state=actual.apply(p);
            var wanted=footingColumn(port,p)?Blocks.DEEPSLATE_BRICKS.defaultBlockState():expected.get(p);
            if(!wanted.equals(state))return false;
            if(RETURN_LAMPS.contains(p)){
                charge.accept(1);
                if(state.hasBlockEntity()||!state.getFluidState().isEmpty()||state.getLightEmission()!=15||!state.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,p))return false;
                for(var face:Direction.values()){charge.accept(1);if(!state.isFaceSturdy(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,p,face))return false;}
            }
        }
        if(MineGradeLayout.footingPort(port)){
            var a=MineGradeLayout.footingAnchor(port);int depth=MineGradeLayout.footingDepth(port);
            // Revalidate source authority rather than trusting the encoded index.
            charge.accept(1);
            if(!ANCHORS.contains(a)||BOUNDARY.contains(a)||!Blocks.DEEPSLATE_BRICKS.defaultBlockState().equals(RETURN_SOURCE.get(a)))return false;
            for(var p:roster(port))if(cell(port,p)){
                charge.accept(1);int y0=p.getX()==a.getX()&&p.getZ()==a.getZ()?-depth:0;
                if(!anchor(port,p.atY(y0)))return false;
                for(int y=y0+1;y<p.getY();y++){charge.accept(1);if(!cell(port,p.atY(y)))return false;}
            }
        }else for(var p:ROSTER)if(cell(p)){charge.accept(1);if(!anchor(p.atY(0)))return false;for(int y=1;y<p.getY();y++){charge.accept(1);if(!cell(p.atY(y)))return false;}}
        return true;
    }
    static boolean sameClip(int port,BlockPos p,Function<BlockPos,BlockPos> world,LongConsumer charge){
        if(port==25)return sameClip(p,world,charge);
        source(port);var tile=new ChunkPos(world.apply(p));
        for(var q:withFooting(port,RETURN_COMPLETE)){charge.accept(1);if(!tile.equals(new ChunkPos(world.apply(q))))return false;}
        return true;
    }
    static boolean typedAllowed(int port,BlockPos p,BlockState state,boolean foundation,BlockState observed){source(port);return typedAllowed(p,state,foundation,observed);}

}
